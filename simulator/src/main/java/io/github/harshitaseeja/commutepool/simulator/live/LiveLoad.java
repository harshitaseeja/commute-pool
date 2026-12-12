package io.github.harshitaseeja.commutepool.simulator.live;

import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * A load test of the live path (experiment 004): many trips started at once, each driver
 * reporting its position along its real route every {@code interval}, each booked rider watching
 * through server-sent events. Measures how long a report takes, and how long until the rider sees
 * the position it carried (report time to arrival at the rider, same clock).
 */
public final class LiveLoad {

    /** What to run. */
    public record Plan(int trips, int watchersPerTrip, Duration interval, Duration duration, double speedup,
                       int setupParallelism) {
    }

    /** One started trip of the test, and its watchers' bookings. */
    private record LoadTrip(UUID id, UUID driver, RouteRecord route, List<UUID[]> watches) {
    }

    /** How long riders and drivers take to all join. */
    static final Duration RAMP = Duration.ofSeconds(20);

    private final LiveApi api;
    private final LiveApi watchApi;
    private final JsonMapper json;
    private final LatencyRecorder reportLatency = new LatencyRecorder();
    private final LatencyRecorder fanOutLatency = new LatencyRecorder();
    private final Map<Integer, LongAdder> reportStatuses = new ConcurrentHashMap<>();
    private final Map<String, LongAdder> riderStates = new ConcurrentHashMap<>();
    private final LongAdder watchFailures = new LongAdder();
    private final Map<String, LongAdder> errors = new ConcurrentHashMap<>();
    private final LongAdder watchersOpen = new LongAdder();
    private volatile boolean stopping;

    /** @param watchUrl where riders watch: another server than drivers report to, to test fan-out between them */
    public LiveLoad(String apiUrl, String watchUrl, JsonMapper json) {
        this.api = new LiveApi(apiUrl, json);
        this.watchApi = new LiveApi(watchUrl, json);
        this.json = json;
    }

    public Map<String, Object> run(Plan plan, List<RouteRecord> routes) throws Exception {
        List<LoadTrip> trips = setUp(plan, routes);
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            // Riders open their streams and drivers join over RAMP, not all in one instant:
            // real trips start across the morning. (Without it, 6,000 connects in 2 s overflow
            // the listen queue: experiment 004 §2.)
            long rampMillis = RAMP.toMillis();
            for (int i = 0; i < trips.size(); i++) {
                LoadTrip t = trips.get(i);
                long delay = rampMillis * i / trips.size();
                t.watches().forEach(w -> threads.submit(() -> {
                    Thread.sleep(delay);
                    watch(t, w);
                    return null;
                }));
            }
            Thread.sleep(rampMillis + 5_000); // every stream open and sent its first update
            Instant end = Instant.now().plus(plan.duration());
            CountDownLatch done = new CountDownLatch(trips.size());
            for (int i = 0; i < trips.size(); i++) {
                LoadTrip t = trips.get(i);
                long delay = rampMillis * i / trips.size();
                threads.submit(() -> {
                    Thread.sleep(delay);
                    drive(t, plan, end, done);
                    return null;
                });
            }
            done.await();
            Thread.sleep(3_000); // the last updates in flight
            stopping = true;
            threads.shutdownNow();
        }
        return summary(plan, trips.size());
    }

    /** Publishes, books and starts every trip, departing a few minutes from now. */
    private List<LoadTrip> setUp(Plan plan, List<RouteRecord> routes) throws Exception {
        Instant departure = Instant.now().plus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS);
        List<LoadTrip> trips = new ArrayList<>();
        Semaphore permits = new Semaphore(plan.setupParallelism());
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<LoadTrip>> futures = new ArrayList<>();
            for (int i = 0; i < plan.trips(); i++) {
                RouteRecord route = routes.get(i % routes.size());
                futures.add(threads.submit(() -> {
                    permits.acquire();
                    try {
                        return setUpOne(route, departure, plan.watchersPerTrip());
                    } finally {
                        permits.release();
                    }
                }));
            }
            for (var f : futures) {
                trips.add(f.get());
            }
        }
        return trips;
    }

    private LoadTrip setUpOne(RouteRecord route, Instant departure, int watchers) throws Exception {
        UUID trip = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        LiveApi.Published published = api.publish(trip, driver, departure, Math.max(route.seats(), watchers), vertices(route));
        List<UUID[]> watches = new ArrayList<>();
        for (int w = 0; w < watchers; w++) {
            UUID booking = UUID.randomUUID();
            UUID rider = UUID.randomUUID();
            bookSomeStretch(trip, booking, rider, published, w);
            watches.add(new UUID[]{booking, rider});
        }
        api.start(trip, driver);
        return new LoadTrip(trip, driver, route, watches);
    }

    /**
     * Books a stretch in the middle of the route. A route that winds back near its start or end
     * has stops refused there (no stops within 300 m of either end), so a few stretches are tried.
     */
    private void bookSomeStretch(UUID trip, UUID booking, UUID rider, LiveApi.Published published, int w)
            throws Exception {
        double[][] stretches = {{0.25, 0.75}, {0.35, 0.6}, {0.2, 0.5}, {0.5, 0.8}, {0.4, 0.55}};
        int points = published.routePoints();
        int first = published.stopNumberOffset() + w; // the driver knows its trip's offset
        Exception last = null;
        for (double[] s : stretches) {
            try {
                api.book(trip, booking, rider, first + (int) (points * s[0]), first + (int) (points * s[1]));
                return;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private void watch(LoadTrip trip, UUID[] booking) {
        watchersOpen.increment();
        try {
            watchApi.watch(trip.id(), booking[0], booking[1], this::onUpdate);
        } catch (Exception e) {
            if (!stopping) {
                watchFailures.increment(); // a stream that broke during the test, not our own shutdown
                error("watch", e);
            }
        } finally {
            watchersOpen.decrement();
        }
    }

    private void onUpdate(String data) {
        long received = System.currentTimeMillis();
        JsonNode update = json.readTree(data);
        String state = update.get("state").asString();
        riderStates.computeIfAbsent(state, s -> new LongAdder()).increment();
        if ("LIVE".equals(state)) {
            long at = Instant.parse(update.get("at").asString()).toEpochMilli();
            fanOutLatency.record((received - at) * 1000);
        }
    }

    /** Reports along the route every interval, starting at a random offset so reports spread evenly. */
    private void drive(LoadTrip trip, Plan plan, Instant end, CountDownLatch done) {
        try {
            long intervalMillis = plan.interval().toMillis();
            Thread.sleep(ThreadLocalRandom.current().nextLong(intervalMillis));
            Instant started = Instant.now();
            while (Instant.now().isBefore(end)) {
                double seconds = Duration.between(started, Instant.now()).toMillis() / 1000.0 * plan.speedup();
                double[] at = positionAt(trip.route(), seconds);
                report(trip, at);
                Thread.sleep(intervalMillis);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            done.countDown();
        }
    }

    /** One report; a failed one is counted (status -1) and the driver carries on, as a phone would. */
    private void report(LoadTrip trip, double[] at) throws InterruptedException {
        long t0 = System.nanoTime();
        int status;
        try {
            status = api.report(trip.id(), trip.driver(), at[0], at[1], Instant.now());
        } catch (IOException e) {
            status = -1;
            error("report", e);
        }
        reportLatency.record((System.nanoTime() - t0) / 1000);
        reportStatuses.computeIfAbsent(status, s -> new LongAdder()).increment();
    }

    private void error(String where, Exception e) {
        String message = String.valueOf(e.getMessage());
        String key = where + ": " + e.getClass().getSimpleName() + " " + message.substring(0, Math.min(80, message.length()));
        errors.computeIfAbsent(key, k -> new LongAdder()).increment();
    }

    /** Where the car is {@code seconds} into its route, interpolating between vertices. */
    static double[] positionAt(RouteRecord route, double seconds) {
        List<RouteRecord.Vertex> v = route.route();
        for (int i = 1; i < v.size(); i++) {
            if (v.get(i).seconds() >= seconds) {
                RouteRecord.Vertex a = v.get(i - 1);
                RouteRecord.Vertex b = v.get(i);
                double span = b.seconds() - a.seconds();
                double f = span <= 0 ? 1 : (seconds - a.seconds()) / span;
                return new double[]{a.lat() + (b.lat() - a.lat()) * f, a.lon() + (b.lon() - a.lon()) * f};
            }
        }
        RouteRecord.Vertex last = v.getLast();
        return new double[]{last.lat(), last.lon()};
    }

    private static List<Map<String, Object>> vertices(RouteRecord route) {
        return route.route().stream().map(v -> Map.<String, Object>of("lat", v.lat(), "lon", v.lon(), "seconds", v.seconds(),
                "stopAllowed", v.stopAllowed())).toList();
    }

    private Map<String, Object> summary(Plan plan, int trips) {
        double seconds = plan.duration().toSeconds();
        long reports = reportStatuses.values().stream().mapToLong(LongAdder::sum).sum();
        return Map.of(
                "trips", trips,
                "watchers", trips * plan.watchersPerTrip(),
                "reportsPerSecond", Math.round(reports / seconds),
                "reportStatuses", counts(reportStatuses),
                "reportMillis", percentiles(reportLatency),
                "riderUpdatesPerSecond", Math.round(fanOutLatency.count() / seconds),
                "fanOutMillis", percentiles(fanOutLatency),
                "riderStates", counts(riderStates),
                "watchFailures", watchFailures.sum(),
                "errors", counts(errors));
    }

    private static Map<String, Double> percentiles(LatencyRecorder r) {
        return Map.of("p50", r.percentileMillis(50), "p95", r.percentileMillis(95), "p99", r.percentileMillis(99),
                "max", r.percentileMillis(100));
    }

    private static <K> Map<String, Long> counts(Map<K, LongAdder> adders) {
        Map<String, Long> out = new TreeMap<>();
        adders.forEach((k, v) -> out.put(String.valueOf(k), v.sum()));
        return out;
    }
}
