package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static io.github.harshitaseeja.commutepool.testing.TestTrips.DEPARTURE;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.EAST_END;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.WEST_END;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.eastbound;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.firstPointEastOf;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.road;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.trip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Offers on the eastbound test road (see {@code TestTrips}): 77.60 to 77.70 along latitude 12.95,
 * leaving 08:30 IST. Rejections are in {@link TripMatcherRejectionTest}.
 */
class TripMatcherTest {

    static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");

    // The rider lives ~110 m north of the road at 77.62 and works ~110 m north of it at 77.69.
    static final GeoPoint HOME = new GeoPoint(12.951, 77.62);
    static final GeoPoint OFFICE = new GeoPoint(12.951, 77.69);
    static final Instant LEAVE_0832 = Instant.parse("2026-12-14T03:02:00Z");

    static final TripMatcher MATCHER = TripMatcher.v1(StraightLineWalking.withDetour(1.0), TrafficModel.EMPTY_ROADS);

    static RideQuery query(GeoPoint start, GeoPoint destination, Instant leave) {
        return new RideQuery(start, destination, leave, SearchSettings.defaults());
    }

    static Offer offer(MatchResult result) {
        assertThat(result).isInstanceOf(Offer.class);
        return (Offer) result;
    }

    @Test
    void riderAlongTheRouteGetsAnAlmostFullMatch() {
        Offer o = offer(MATCHER.match(eastbound(3), query(HOME, OFFICE, LEAVE_0832), NOW));

        // The road is ~10.84 km in 217 pieces of ~49.9 m. The nearest point to HOME is index 43
        // (~2,147 m along, ~113 m walk), so the driver is due ~214.7 s after 03:00.
        assertThat(o.pickup().index()).isEqualTo(43);
        assertThat(o.walk().meters()).isCloseTo(113, within(1.0));
        assertThat(o.pickupEta()).isBetween(Instant.parse("2026-12-14T03:03:34Z"), Instant.parse("2026-12-14T03:03:35Z"));
        assertThat(o.drop().point().lon()).isCloseTo(77.69, within(0.0006));
        assertThat(o.remainingMeters()).isCloseTo(112, within(2.0));
        assertThat(o.matchFraction()).isGreaterThan(0.98);
        assertThat(o.carShare()).isEqualTo(1.0);
        assertThat(o.seatInterval()).isEqualTo(new SeatInterval(o.pickup().index(), o.drop().index()));
    }

    @Test
    void theRidePathIsTheRoadFromPickupToDropAndNothingElse() {
        Offer o = offer(MATCHER.match(eastbound(3), query(HOME, OFFICE, LEAVE_0832), NOW));

        assertThat(o.ridePath()).hasSize(o.drop().index() - o.pickup().index() + 1);
        assertThat(o.ridePath().getFirst()).isEqualTo(o.pickup().point());
        assertThat(o.ridePath().getLast()).isEqualTo(o.drop().point());
    }

    @Test
    void earlierPickupsInsideTheWindowAreOffered() {
        // Rider wants to leave 08:45; the car passes ~08:34, within the 15-minute "earlier" window.
        Instant leave0845 = Instant.parse("2026-12-14T03:15:00Z");
        assertThat(MATCHER.match(eastbound(3), query(HOME, OFFICE, leave0845), NOW)).isInstanceOf(Offer.class);
    }

    @Test
    void longerWalkCanCatchACarThatWouldMeanTooLongAWaitAtTheNearestPoint() {
        // The 08:00 rider would wait ~32 min at the nearest point (over the 30 min limit). Further
        // back along the road the car comes a bit earlier and the longer walk uses up time, so the
        // wait drops under 30 min. The rules allow it: the window is measured from when the rider
        // reaches the pickup. (Open problem 1: is this what riders want?)
        Instant leave0800 = Instant.parse("2026-12-14T02:30:00Z");

        Offer o = offer(MATCHER.match(eastbound(3), query(HOME, OFFICE, leave0800), NOW));

        assertThat(o.walk().meters()).isGreaterThan(200);
        assertThat(o.pickup().point().lon()).isLessThan(77.62);
        assertThat(Duration.between(leave0800.plus(o.walk().duration()), o.pickupEta()))
                .isLessThanOrEqualTo(Duration.ofMinutes(30));
    }

    @Test
    void partialMatchDropsTheRiderAtTheLastUsefulPoint() {
        GeoPoint beyondTheRoute = new GeoPoint(12.95, 77.80); // ~10.8 km past where the driver ends
        Trip trip = eastbound(3);
        RideQuery loose = new RideQuery(HOME, beyondTheRoute, LEAVE_0832, SearchSettings.defaults().withMinMatch(0.3));

        Offer o = offer(MATCHER.match(trip, loose, NOW));

        assertThat(o.drop().index()).isEqualTo(trip.route().lastIndex());
        assertThat(o.matchFraction()).isCloseTo(0.444, within(0.01));
    }

    @Test
    void seatFreedAtThePickupPointIsOffered() {
        Trip trip = eastbound(1);
        Offer alone = offer(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW));
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, alone.pickup().index()), 1, TestIds.pin(), NOW);

        assertThat(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW)).isEqualTo(alone);
    }

    @Test
    void riderIsDroppedWhereTheCarFillsUp() {
        Trip trip = eastbound(1);
        RoutePoint fillsUp = firstPointEastOf(trip.route(), 77.66);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(fillsUp.index(), trip.route().lastIndex()), 1, TestIds.pin(), NOW);

        Offer o = offer(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW));

        assertThat(o.drop()).isEqualTo(fillsUp);
        assertThat(o.matchFraction()).isBetween(0.5, 0.6);
    }

    @Test
    void multiSeatSearchNeedsThatManyFreeSeats() {
        Trip trip = eastbound(3);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, trip.route().lastIndex()), 2, TestIds.pin(), NOW);
        RideQuery two = new RideQuery(HOME, OFFICE, LEAVE_0832, SearchSettings.defaults().withSeats(2));

        assertThat(MATCHER.match(trip, two, NOW)).isEqualTo(new MatchResult.Rejected(Rejection.NO_FREE_SEAT_NEARBY));
        assertThat(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW)).isInstanceOf(Offer.class);
    }

    @Test
    void noPickupWhereTheCarCannotStop() {
        // No stopping between 77.615 and 77.625 (say, a flyover): the pickup moves off it.
        Trip trip = trip(3, road(p -> p.lon() < 77.615 || p.lon() > 77.625, WEST_END, EAST_END));

        Offer o = offer(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW));

        assertThat(o.pickup().point().lon()).isNotCloseTo(77.62, within(0.005));
        assertThat(o.walk().meters()).isGreaterThan(500);
    }

    @Test
    void trafficFactorStretchesTheEta() {
        TripMatcher inTraffic = TripMatcher.v1(StraightLineWalking.withDetour(1.0), departure -> 2.0);
        Instant leave0835 = Instant.parse("2026-12-14T03:05:00Z");

        Offer o = offer(inTraffic.match(eastbound(3), query(HOME, OFFICE, leave0835), NOW));

        // Same index 43 pickup, ~214.7 s on empty roads, doubled.
        assertThat(o.pickupEta()).isBetween(Instant.parse("2026-12-14T03:07:09Z"), Instant.parse("2026-12-14T03:07:10Z"));
    }

    @Test
    void routePassingTwicePicksUpWhereTheWalkIsShortest() {
        // East along 12.95, a U-turn ~220 m north, then back west along 12.952 (like an ORR U-turn).
        Trip uTurn = trip(3, new GeoPoint(12.95, 77.60), new GeoPoint(12.95, 77.64),
                new GeoPoint(12.952, 77.64), new GeoPoint(12.952, 77.60));
        GeoPoint nearReturnLeg = new GeoPoint(12.9535, 77.62); // ~170 m from the return leg, ~390 m from the outbound
        GeoPoint westEnd = new GeoPoint(12.9525, 77.605);
        SearchSettings wideWindow = SearchSettings.defaults().withWindow(Duration.ofMinutes(60), Duration.ofMinutes(60));

        Offer o = offer(MATCHER.match(uTurn, new RideQuery(nearReturnLeg, westEnd, LEAVE_0832, wideWindow), NOW));

        assertThat(o.pickup().point().lat()).isCloseTo(12.952, within(1e-6));
        assertThat(o.walk().meters()).isCloseTo(167, within(5.0));
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, -1, Double.POSITIVE_INFINITY})
    void refusesNonsenseFromTheDestinationPort(double nonsense) {
        DistanceToDestination broken = (points, d) -> points.stream().mapToDouble(p -> nonsense).toArray();
        TripMatcher matcher = new TripMatcher(StraightLineWalking.withDetour(1.0), broken, TrafficModel.EMPTY_ROADS,
                new ShortestWalkPickup());

        assertThatThrownBy(() -> matcher.match(eastbound(3), query(HOME, OFFICE, LEAVE_0832), NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesTheWrongNumberOfDistances() {
        TripMatcher matcher = new TripMatcher(StraightLineWalking.withDetour(1.0), (points, d) -> new double[0],
                TrafficModel.EMPTY_ROADS, new ShortestWalkPickup());

        assertThatThrownBy(() -> matcher.match(eastbound(3), query(HOME, OFFICE, LEAVE_0832), NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, 0.5, 3.0, Double.POSITIVE_INFINITY})
    void refusesNonsenseFromTheTrafficPort(double nonsense) {
        TripMatcher matcher = TripMatcher.v1(StraightLineWalking.withDetour(1.0), departure -> nonsense);

        assertThatThrownBy(() -> matcher.match(eastbound(3), query(HOME, OFFICE, LEAVE_0832), NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void uTurnRouteOffersTheLegThatGoesTheRidersWay() {
        // Same U-turn as above, but this rider heads east. The return leg is nearer (~170 m) but
        // goes west; the outbound leg (~390 m) goes their way. The matcher must not commit to the
        // nearer pickup before checking there is a drop that works after it.
        Trip uTurn = trip(3, new GeoPoint(12.95, 77.60), new GeoPoint(12.95, 77.64),
                new GeoPoint(12.952, 77.64), new GeoPoint(12.952, 77.60));
        GeoPoint nearReturnLeg = new GeoPoint(12.9535, 77.62);
        GeoPoint eastOfTheUTurn = new GeoPoint(12.95, 77.636);

        Offer o = offer(MATCHER.match(uTurn, query(nearReturnLeg, eastOfTheUTurn, LEAVE_0832), NOW));

        assertThat(o.pickup().point().lat()).isCloseTo(12.95, within(1e-6));
        assertThat(o.walk().meters()).isCloseTo(390, within(5.0));
        assertThat(o.matchFraction()).isGreaterThan(0.95);
    }

    @Test
    void carFullJustAfterTheNearestPointOffersALaterPickup() {
        // Capacity 1, someone rides points 44-47. Getting in at the nearest point (43) means getting
        // out at 44, nowhere near the office. Walking a bit further to 47 gives a real ride.
        Trip trip = eastbound(1);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(44, 47), 1, TestIds.pin(), NOW);

        Offer o = offer(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW));

        assertThat(o.pickup().index()).isGreaterThanOrEqualTo(47);
        assertThat(o.matchFraction()).isGreaterThan(0.98);
    }

    @Test
    void endsOfTheTestRoadAreWhereWeSayTheyAre() {
        Trip trip = eastbound(3);
        assertThat(trip.route().point(0).point()).isEqualTo(WEST_END);
        assertThat(trip.route().point(trip.route().lastIndex()).point()).isEqualTo(EAST_END);
        assertThat(trip.departure()).isEqualTo(DEPARTURE);
    }

    @Test
    void theDropAreaShrinksAsTheRiderAsksForMoreOfTheWay() {
        double homeToOffice = Distance.meters(HOME, OFFICE);
        RideQuery half = query(HOME, OFFICE, LEAVE_0832);
        RideQuery all = new RideQuery(HOME, OFFICE, LEAVE_0832, SearchSettings.defaults().withMinMatch(1.0));
        RideQuery any = new RideQuery(HOME, OFFICE, LEAVE_0832, SearchSettings.defaults().withMinMatch(0.0));

        assertThat(MATCHER.searchBounds(half).dropArea()).isEqualTo(new Circle(OFFICE, 0.5 * homeToOffice));
        assertThat(MATCHER.searchBounds(all).dropArea().radiusMeters()).isZero();
        assertThat(MATCHER.searchBounds(any).dropArea().radiusMeters()).isEqualTo(homeToOffice);
    }

    @Test
    void theDropAreaOfASearchGoingNowhereIsJustTheDestination() {
        assertThat(MATCHER.searchBounds(query(HOME, HOME, LEAVE_0832)).dropArea()).isEqualTo(new Circle(HOME, 0));
    }

    @Test
    void theDropAreaUsesTheDistancePortNotTheStraightLine() {
        DistanceToDestination doubled = (points, destination) ->
                points.stream().mapToDouble(p -> 2 * Distance.meters(p, destination)).toArray();
        TripMatcher roads = new TripMatcher(StraightLineWalking.withDetour(1.0), doubled, TrafficModel.EMPTY_ROADS,
                new ShortestWalkPickup());

        assertThat(roads.searchBounds(query(HOME, OFFICE, LEAVE_0832)).dropArea().radiusMeters())
                .isCloseTo(Distance.meters(HOME, OFFICE), within(1e-6));
    }
}
