package io.github.harshitaseeja.commutepool.app.adapter.out.walking;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.SearchSettings;
import io.github.harshitaseeja.commutepool.matching.Walk;
import io.github.harshitaseeja.commutepool.matching.WalkingDistance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link WalkingDistance} on the real footpath network, from a local GraphHopper (ADR-0012).
 *
 * <p>A search asks for walks from one origin (the rider's start) to many pickups, so the first
 * call for an origin fetches the whole shortest-path tree within {@link SearchSettings#MAX_RADIUS_METERS}
 * in one request (3–15 ms on a warm local GraphHopper), and every later call is a few lookups in
 * memory. Trees are kept per origin (a rider tweaking their search reuses theirs), oldest-inserted
 * out first, and concurrent first calls for one origin share one request. Reads of the cache take
 * no lock: a synchronized cache here cost throughput under load (experiment 005 §5).
 *
 * <p>Walks come from {@code fallback} (straight line × detour) whenever the tree can't answer, so
 * this adapter never hides an offer the fallback would show:
 * <ul>
 *   <li>GraphHopper fails, times out (headers and body both), or answers with something we can't
 *       read: fallback, and GraphHopper is left alone for {@link #COOL_OFF} (a circuit breaker).
 *       After that, one request at a time probes it until it answers (half-open), so a
 *       still-dead GraphHopper costs one search a timeout, not every search arriving then
 *       (experiment 006 §2);</li>
 *   <li>GraphHopper refuses this origin (4xx: a lake, the airfield) or its tree is a tiny island:
 *       fallback for this origin only, remembered for {@link #BAD_ORIGIN_FOR}, without tripping
 *       the breaker for everyone else;</li>
 *   <li>the pickup is near no edge of the tree: the tree holds only the shortest-path edges, not
 *       every street, so a missing edge is not proof there's no way to walk there.</li>
 * </ul>
 */
public final class GraphHopperWalking implements WalkingDistance {

    private static final Logger log = LoggerFactory.getLogger(GraphHopperWalking.class);

    /** After a failure, GraphHopper isn't asked again for this long. */
    public static final Duration COOL_OFF = Duration.ofSeconds(10);
    /** An origin GraphHopper refused, or that sits on a footpath island, is not asked about again for this long. */
    public static final Duration BAD_ORIGIN_FOR = Duration.ofMinutes(10);
    /** A tree with fewer edges is an island (a park path, a campus), not the street network. */
    public static final int MIN_EDGES = 10;

    private static final String COLUMNS = "longitude,latitude,distance,prev_longitude,prev_latitude,prev_distance";

    private final HttpClient http;
    private final String baseUrl;
    private final Duration timeout;
    private final double metersPerSecond;
    private final WalkingDistance fallback;
    private final Clock clock;
    private final int cachedTrees;
    private final Map<GeoPoint, WalkingTree> trees = new ConcurrentHashMap<>();
    private final Queue<GeoPoint> insertionOrder = new ConcurrentLinkedQueue<>();
    private final Map<GeoPoint, Instant> badOrigins = new ConcurrentHashMap<>();
    private final Map<GeoPoint, CompletableFuture<Optional<WalkingTree>>> inFlight = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> coolOffUntil = new AtomicReference<>(Instant.MIN);
    /** Set when GraphHopper failed; cleared by the next success. */
    private volatile boolean broken;
    /** While broken, one request at a time probes GraphHopper; everyone else falls back (half-open). */
    private final AtomicBoolean probing = new AtomicBoolean();
    private final AtomicLong fallbacks = new AtomicLong();

    public GraphHopperWalking(HttpClient http, String baseUrl, Duration timeout, double metersPerSecond,
                              WalkingDistance fallback, int cachedTrees, Clock clock) {
        this.http = Objects.requireNonNull(http, "http");
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (!(metersPerSecond > 0) || cachedTrees < 1 || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("walking speed, cached trees and timeout must be positive");
        }
        this.metersPerSecond = metersPerSecond;
        this.cachedTrees = cachedTrees;
    }

    @Override
    public Optional<Walk> walk(GeoPoint from, GeoPoint to) {
        OptionalDouble meters = treeFrom(from).map(tree -> tree.metersTo(to)).orElse(OptionalDouble.empty());
        if (meters.isEmpty()) {
            fallbacks.incrementAndGet();
            return fallback.walk(from, to);
        }
        double m = meters.getAsDouble();
        return Optional.of(new Walk(m, Duration.ofMillis(Math.round(m / metersPerSecond * 1000))));
    }

    /** Walks answered by the fallback so far. */
    public long fallbacks() {
        return fallbacks.get();
    }

    private Optional<WalkingTree> treeFrom(GeoPoint origin) {
        WalkingTree cached = trees.get(origin);
        if (cached != null) {
            return Optional.of(cached);
        }
        Instant now = clock.instant();
        if (now.isBefore(coolOffUntil.get()) || now.isBefore(badOrigins.getOrDefault(origin, Instant.MIN))) {
            return Optional.empty();
        }
        boolean probe = broken;
        if (probe && !probing.compareAndSet(false, true)) {
            return Optional.empty(); // half-open: someone else is checking whether GraphHopper is back
        }
        try {
            return fetchShared(origin);
        } finally {
            if (probe) {
                probing.set(false);
            }
        }
    }

    private Optional<WalkingTree> fetchShared(GeoPoint origin) {
        CompletableFuture<Optional<WalkingTree>> mine = new CompletableFuture<>();
        CompletableFuture<Optional<WalkingTree>> shared = inFlight.putIfAbsent(origin, mine);
        if (shared != null) {
            return waitFor(shared);
        }
        try {
            Optional<WalkingTree> fetched = fetch(origin);
            fetched.ifPresent(t -> remember(origin, t));
            mine.complete(fetched);
            return fetched;
        } finally {
            mine.complete(Optional.empty()); // whatever went wrong, nobody waits on this forever
            inFlight.remove(origin, mine);
        }
    }

    private Optional<WalkingTree> waitFor(CompletableFuture<Optional<WalkingTree>> shared) {
        try {
            return shared.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException | TimeoutException e) {
            return Optional.empty();
        }
    }

    /** The tree, or empty: on failure (breaker), or for an origin GraphHopper refuses or strands. */
    private Optional<WalkingTree> fetch(GeoPoint origin) {
        String url = String.format(Locale.ROOT, "%s/spt?profile=foot&point=%.6f,%.6f&distance_limit=%d&columns=%s",
                baseUrl, origin.lat(), origin.lon(), Math.round(treeLimitMeters()), COLUMNS);
        CompletableFuture<HttpResponse<String>> call = http.sendAsync(
                HttpRequest.newBuilder(URI.create(url)).timeout(timeout).build(), HttpResponse.BodyHandlers.ofString());
        try {
            HttpResponse<String> response = call.get(timeout.toMillis(), TimeUnit.MILLISECONDS); // the body too
            if (response.statusCode() < 500) {
                broken = false; // it answered, even if not with a tree: GraphHopper is up
            }
            if (response.statusCode() >= 400 && response.statusCode() < 500) {
                return badOrigin(origin, "HTTP " + response.statusCode());
            }
            if (response.statusCode() != 200) {
                return failed("HTTP " + response.statusCode());
            }
            WalkingTree tree = WalkingTree.fromCsv(origin, response.body(), treeLimitMeters());
            return tree.size() < MIN_EDGES ? badOrigin(origin, tree.size() + " edges") : Optional.of(tree);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            call.cancel(true);
            return failed(e.toString());
        }
    }

    /** How far the tree reaches: the largest search radius, plus the snap to the nearest edge. */
    private static double treeLimitMeters() {
        return SearchSettings.MAX_RADIUS_METERS + WalkingTree.SNAP_METERS;
    }

    private Optional<WalkingTree> badOrigin(GeoPoint origin, String why) {
        badOrigins.put(origin, clock.instant().plus(BAD_ORIGIN_FOR));
        if (badOrigins.size() > cachedTrees) {
            badOrigins.values().removeIf(until -> until.isBefore(clock.instant()));
        }
        log.debug("No walking tree from {} ({}): straight-line walks for it", origin, why);
        return Optional.empty();
    }

    /**
     * Opens the breaker. A request that was already waiting when a probe succeeded can still time
     * out and open it again for one cool-off: rare, and harmless (walks fall back meanwhile).
     */
    private Optional<WalkingTree> failed(String why) {
        broken = true;
        Instant until = clock.instant().plus(COOL_OFF);
        if (coolOffUntil.getAndSet(until).isBefore(clock.instant())) {
            log.warn("GraphHopper walking failed ({}); straight-line walks for {} s ({} fallback walks so far)",
                    why, COOL_OFF.toSeconds(), fallbacks.get());
        }
        return Optional.empty();
    }

    /** Keeps the tree, then drops the oldest-inserted while there are too many (races may keep a few extra). */
    private void remember(GeoPoint origin, WalkingTree tree) {
        if (trees.put(origin, tree) == null) {
            insertionOrder.add(origin);
        }
        while (trees.size() > cachedTrees) {
            GeoPoint oldest = insertionOrder.poll();
            if (oldest == null) {
                break;
            }
            trees.remove(oldest);
        }
    }
}
