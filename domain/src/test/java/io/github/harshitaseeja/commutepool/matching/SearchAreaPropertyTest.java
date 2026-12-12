package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.RandomDistribution;
import net.jqwik.api.Tuple;
import net.jqwik.api.statistics.Statistics;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Search may skip a trip whose route misses the pickup area or the drop area, or that is never on
 * the road in the pickup window (ADR-0007), or whose best possible score can't make the list
 * (ADR-0008). That is only safe if every offer the matcher makes has its pickup and drop inside
 * the areas, its pickup time inside the window and its score within the bound, whatever the rider,
 * settings, route and seats taken, and even when the walking and distance adapters undershoot the
 * straight line, which their contracts forbid and the matcher must absorb.
 */
class SearchAreaPropertyTest {

    private static final Instant NOW = TestTrips.DEPARTURE.minus(Duration.ofHours(3));

    /**
     * @param walkFactor         the walking adapter reports straight line × this, at 1.3 m/s
     * @param destinationFactor  the distance adapter reports straight line × this
     */
    record Case(GeoPoint start, GeoPoint destination, Instant leave, SearchSettings settings, double walkFactor,
                double destinationFactor) {
    }

    @Property(tries = 2000)
    void everyOfferMeetsTheSearchBounds(@ForAll("cases") Case c, @ForAll("trips") Trip trip) {
        RideQuery query = new RideQuery(c.start(), c.destination(), c.leave(), c.settings());
        TripMatcher matcher = new TripMatcher(scaledWalking(c.walkFactor()), scaledDistance(c.destinationFactor()),
                TrafficModel.EMPTY_ROADS, new ShortestWalkPickup());

        MatchResult result = matcher.match(trip, query, NOW);

        Statistics.label("offer").collect(result instanceof Offer);
        Statistics.label("offer").coverage(cov -> cov.check(true).percentage(p -> p >= 5));
        if (result instanceof Offer offer) {
            SearchBounds bounds = matcher.searchBounds(query);
            assertThat(bounds.pickupArea().contains(offer.pickup().point())).isTrue();
            assertThat(bounds.dropArea().contains(offer.drop().point())).isTrue();
            assertThat(query.pickupWindow(NOW).contains(offer.pickupEta())).isTrue();
            assertThat(offer.rankScore()).isLessThanOrEqualTo(bounds.bestScore(
                    closestApproach(trip, c.start()), closestApproach(trip, c.destination()), trip.route().lengthMeters()));
        }
    }

    private static WalkingDistance scaledWalking(double factor) {
        return (from, to) -> {
            double meters = Distance.meters(from, to) * factor;
            return Optional.of(new Walk(meters, Duration.ofMillis(Math.round(meters / 1.3 * 1000))));
        };
    }

    private static DistanceToDestination scaledDistance(double factor) {
        return (points, destination) -> points.stream().mapToDouble(p -> Distance.meters(p, destination) * factor).toArray();
    }

    /** The straight-line distance from {@code p} to the nearest point of the trip's route. */
    private static double closestApproach(Trip trip, GeoPoint p) {
        return trip.route().geometry().stream().mapToDouble(q -> Distance.meters(p, q)).min().orElseThrow();
    }

    @Provide
    Arbitrary<Trip> trips() {
        Trip fullFromTheMiddle = TestTrips.eastbound(2);
        int middle = fullFromTheMiddle.route().lastIndex() / 2;
        fullFromTheMiddle.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(middle, middle + 60), 2, TestIds.pin(), NOW);
        Trip zigzag = TestTrips.trip(3, TestTrips.WEST_END, new GeoPoint(12.958, 77.63), new GeoPoint(12.944, 77.66),
                new GeoPoint(12.956, 77.68), TestTrips.EAST_END);
        return Arbitraries.of(TestTrips.eastbound(1), TestTrips.eastbound(3), fullFromTheMiddle, zigzag);
    }

    /**
     * Mostly riders heading east along the eastbound test road (12.95 N, 77.60 to 77.70 E), so
     * plenty of cases end in an offer; some scattered anywhere around it, in any direction.
     */
    @Provide
    Arbitrary<Case> cases() {
        Arbitrary<SearchSettings> settings = Combinators.combine(
                uniform(100, SearchSettings.MAX_RADIUS_METERS),
                Arbitraries.integers().between(0, 60),
                Arbitraries.integers().between(0, 60),
                uniform(0, 1)).as((radius, earlier, later, minMatch) ->
                new SearchSettings(radius, Duration.ofMinutes(earlier), Duration.ofMinutes(later), minMatch, 1));
        Arbitrary<Instant> leave = Arbitraries.integers().between(-20, 25)
                .map(m -> TestTrips.DEPARTURE.plus(Duration.ofMinutes(m)));
        Arbitrary<Double> walkFactor = uniform(0.5, 2.0);       // below 1 breaks the walking contract
        Arbitrary<Double> destinationFactor = uniform(0.7, 1.5); // below 1 breaks the distance contract
        Arbitrary<Case> eastbound = Combinators.combine(
                uniform(12.94, 12.96), uniform(77.58, 77.69),
                uniform(12.94, 12.96), uniform(0.005, 0.12),
                leave, settings, walkFactor, destinationFactor).as((lat, lon, toLat, eastBy, l, st, w, d) ->
                new Case(new GeoPoint(lat, lon), new GeoPoint(toLat, lon + eastBy), l, st, w, d));
        Arbitrary<GeoPoint> anywhere = Combinators.combine(
                uniform(12.93, 12.97),
                uniform(77.58, 77.72)).as(GeoPoint::new);
        Arbitrary<Case> scattered = Combinators.combine(anywhere, anywhere, leave, settings, walkFactor, destinationFactor)
                .as(Case::new);
        return Arbitraries.frequencyOf(Tuple.of(4, eastbound), Tuple.of(1, scattered));
    }

    /**
     * Evenly spread over the range, to six decimals (~0.1 m in degrees). jqwik's default leans
     * towards the ends of a range and keeps two decimals, which put most riders on a few corners.
     */
    private static Arbitrary<Double> uniform(double min, double max) {
        return Arbitraries.doubles().between(min, max).ofScale(6).withDistribution(RandomDistribution.uniform());
    }
}
