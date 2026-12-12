package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.matching.MatchResult;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.PickupWindow;
import io.github.harshitaseeja.commutepool.matching.Rejection;
import io.github.harshitaseeja.commutepool.matching.RideQuery;
import io.github.harshitaseeja.commutepool.matching.SearchBounds;
import io.github.harshitaseeja.commutepool.matching.TripMatcher;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Use case: a rider searches for rides (framing §5, §6).
 *
 * <p>Two stages, as in every system we studied (industry review §8): the store narrows the trips
 * down with the matcher's necessary conditions (where the route must pass, when the car must be
 * on the road; ADR-0007), then the matcher decides each one exactly.
 *
 * <p>In Bengaluru's shared corridors hundreds of trips can match one rider, to show twenty. So the
 * second stage is a top-k search (ADR-0008): candidates come back cheaply with a bound on the best
 * score each could reach, are loaded and matched best bound first, in growing batches, and the
 * search stops once the twenty best offers found beat every bound left. The result is exactly what
 * matching every candidate would give.
 */
public final class SearchRides {

    public static final int MAX_OFFERS = 20;

    /** Trips loaded per round trip to the store, at first; doubles each batch up to {@link #MAX_BATCH}. */
    static final int FIRST_BATCH = 32;
    static final int MAX_BATCH = 512;

    /**
     * The best offers, plus why the other trips were rejected: the counts feed the match-rate
     * metric and a "why no rides?" message (framing §14).
     *
     * @param tripsConsidered  candidates asked for from the store (a trip it couldn't rebuild counts
     *                         here but in neither offers nor rejections)
     * @param tripsSkipped     candidates never loaded: their best possible score couldn't make the list
     */
    public record Result(List<Offer> offers, int tripsConsidered, int tripsSkipped, Map<Rejection, Integer> rejections) {
        public Result {
            offers = List.copyOf(offers);
            rejections = Map.copyOf(rejections);
        }

        static Result none() {
            return new Result(List.of(), 0, 0, Map.of());
        }
    }

    /** A candidate with the best score it could reach for this query. */
    private record Ranked(TripId tripId, double bestScore) {
    }

    private final Trips trips;
    private final TripMatcher matcher;
    private final ServiceArea area;
    private final Duration budget;
    private final Clock clock;

    /** @param budget  how long one search may take before it gives up ({@link SearchTooSlowException}) */
    public SearchRides(Trips trips, TripMatcher matcher, ServiceArea area, Duration budget, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.matcher = Objects.requireNonNull(matcher, "matcher");
        this.area = Objects.requireNonNull(area, "area");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (budget.isNegative() || budget.isZero()) {
            throw new IllegalArgumentException("budget must be positive: " + budget);
        }
    }

    /**
     * @throws IllegalArgumentException if the start or destination is outside the service area
     * @throws SearchTooSlowException   if the search runs past its budget
     */
    public Result search(RideQuery query) {
        area.requireInside(query.start(), "start");
        area.requireInside(query.destination(), "destination");
        Instant now = clock.instant();
        PickupWindow window = query.pickupWindow(now);
        if (window.isEmpty()) {
            return Result.none(); // the whole window has passed
        }
        SearchBounds bounds = matcher.searchBounds(query);
        List<TripCandidate> candidates = trips.candidates(new TripFilter(bounds.pickupArea(), bounds.dropArea(), window));
        return new TopK(query, now, rankBestFirst(candidates, bounds)).run();
    }

    private static List<Ranked> rankBestFirst(List<TripCandidate> candidates, SearchBounds bounds) {
        return candidates.stream()
                .map(c -> new Ranked(c.tripId(), bounds.bestScore(c.startToRouteAtLeast(),
                        c.destinationToRouteAtLeast(), c.routeMetersAtMost())))
                .sorted(Comparator.comparingDouble(Ranked::bestScore).reversed())
                .toList();
    }

    /** One top-k search over ranked candidates (the "method object" pattern, like TripMatcher's Attempt). */
    private final class TopK {
        private final RideQuery query;
        private final Instant now;
        private final List<Ranked> ranked;
        private final BestOffers best = new BestOffers(MAX_OFFERS);
        private final Map<Rejection, Integer> rejections = new EnumMap<>(Rejection.class);
        private int loaded;

        TopK(RideQuery query, Instant now, List<Ranked> ranked) {
            this.query = query;
            this.now = now;
            this.ranked = ranked;
        }

        Result run() {
            Instant deadline = now.plus(budget);
            int batch = FIRST_BATCH;
            while (loaded < ranked.size() && !best.beatsEvery(ranked.get(loaded).bestScore())) {
                if (clock.instant().isAfter(deadline)) {
                    throw new SearchTooSlowException(budget, loaded);
                }
                List<Ranked> next = ranked.subList(loaded, Math.min(loaded + batch, ranked.size()));
                trips.findAll(next.stream().map(Ranked::tripId).toList(), now).forEach(this::match);
                loaded += next.size();
                batch = Math.min(batch * 2, MAX_BATCH);
            }
            return new Result(best.bestFirst(), loaded, ranked.size() - loaded, rejections);
        }

        private void match(Trip trip) {
            switch (matcher.match(trip, query, now)) {
                case Offer offer -> best.add(offer);
                case MatchResult.Rejected rejected -> rejections.merge(rejected.reason(), 1, Integer::sum);
            }
        }
    }
}
