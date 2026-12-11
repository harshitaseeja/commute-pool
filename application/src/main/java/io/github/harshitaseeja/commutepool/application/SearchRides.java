package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.matching.MatchResult;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.Rejection;
import io.github.harshitaseeja.commutepool.matching.RideQuery;
import io.github.harshitaseeja.commutepool.matching.TripMatcher;
import io.github.harshitaseeja.commutepool.trip.Trip;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Use case: a rider searches for rides (framing §5, §6).
 *
 * <p>M0 is the naive scan (ADR-0003): load every trip that could be near the rider at the right
 * time, by departure alone, and run the matcher on each. The load test is expected to break this,
 * which is the measured reason for the PostGIS index.
 */
public final class SearchRides {

    /**
     * A slow walk, used only to bound how late a rider can reach a pickup within the radius.
     * Must stay slower than any walking adapter's pace, or search could skip a reachable trip.
     */
    static final double SLOWEST_WALK_METERS_PER_SECOND = 0.8;

    public static final int MAX_OFFERS = 20;

    /**
     * The best offers, plus why the other trips were rejected: the counts feed the match-rate
     * metric and a "why no rides?" message (framing §14).
     */
    public record Result(List<Offer> offers, int tripsConsidered, Map<Rejection, Integer> rejections) {
        public Result {
            offers = List.copyOf(offers);
            rejections = Map.copyOf(rejections);
        }
    }

    private final Trips trips;
    private final TripMatcher matcher;
    private final Clock clock;

    public SearchRides(Trips trips, TripMatcher matcher, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.matcher = Objects.requireNonNull(matcher, "matcher");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Result search(RideQuery query) {
        Instant now = clock.instant();
        List<Trip> candidates = trips.couldBeDrivingBetween(earliestPickup(query, now), latestPickup(query), now);
        List<Offer> offers = new ArrayList<>();
        Map<Rejection, Integer> rejections = new EnumMap<>(Rejection.class);
        for (Trip trip : candidates) {
            switch (matcher.match(trip, query, now)) {
                case Offer offer -> offers.add(offer);
                case MatchResult.Rejected rejected -> rejections.merge(rejected.reason(), 1, Integer::sum);
            }
        }
        offers.sort(Offer.BEST_FIRST);
        return new Result(offers.subList(0, Math.min(MAX_OFFERS, offers.size())), candidates.size(), rejections);
    }

    /** No pickup before the window opens, and never in the past. */
    static Instant earliestPickup(RideQuery query, Instant now) {
        Instant windowOpens = query.leaveTime().minus(query.settings().earlierBy());
        return windowOpens.isAfter(now) ? windowOpens : now;
    }

    /** No pickup after the rider, walking slowly to the edge of the radius, would stop waiting. */
    static Instant latestPickup(RideQuery query) {
        long longestWalkSeconds = Math.round(query.settings().pickupRadiusMeters() / SLOWEST_WALK_METERS_PER_SECOND);
        return query.leaveTime().plusSeconds(longestWalkSeconds).plus(query.settings().laterBy());
    }
}
