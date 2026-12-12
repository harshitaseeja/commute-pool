package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.HOME;
import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.LEAVE_0832;
import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.MATCHER;
import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.NOW;
import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.OFFICE;
import static io.github.harshitaseeja.commutepool.matching.TripMatcherTest.query;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.WEST_END;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.EAST_END;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.eastbound;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.road;
import static io.github.harshitaseeja.commutepool.testing.TestTrips.trip;
import static org.assertj.core.api.Assertions.assertThat;

/** One test per {@link Rejection}, each the smallest change from a working match. */
class TripMatcherRejectionTest {

    private static void assertRejected(MatchResult result, Rejection reason) {
        assertThat(result).isEqualTo(new MatchResult.Rejected(reason));
    }

    @Test
    void sameStartAndDestination() {
        assertRejected(MATCHER.match(eastbound(3), query(HOME, HOME, LEAVE_0832), NOW),
                Rejection.SAME_START_AND_DESTINATION);
    }

    @Test
    void routeNotNearby() {
        GeoPoint farNorth = new GeoPoint(12.97, 77.62); // ~2.2 km from the road
        assertRejected(MATCHER.match(eastbound(3), query(farNorth, OFFICE, LEAVE_0832), NOW),
                Rejection.ROUTE_NOT_NEARBY);
    }

    @Test
    void noFreeSeatNearby() {
        Trip full = eastbound(1);
        full.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, full.route().lastIndex()), 1, TestIds.pin(), NOW);

        assertRejected(MATCHER.match(full, query(HOME, OFFICE, LEAVE_0832), NOW), Rejection.NO_FREE_SEAT_NEARBY);
    }

    @Test
    void noPickupOnTimeWhenTheDriverHasAlreadyPassed() {
        Instant leave0930 = Instant.parse("2026-12-14T04:00:00Z");
        assertRejected(MATCHER.match(eastbound(3), query(HOME, OFFICE, leave0930), NOW), Rejection.NO_PICKUP_ON_TIME);
    }

    @Test
    void noPickupOnTimeWhenTheCarPassedBeforeTheSearch() {
        // "Leave now" at 08:40, searched at 08:40: the car passed the rider's stop at ~08:33:35.
        // The 15-minute "earlier" window would allow it, but nobody can catch a car in the past.
        Instant now0840 = Instant.parse("2026-12-14T03:10:00Z");
        assertRejected(MATCHER.match(eastbound(3), query(HOME, OFFICE, now0840), now0840), Rejection.NO_PICKUP_ON_TIME);
    }

    /**
     * 900 m from the road at 0.6 m/s (a walking adapter counting waits at junctions, say) is a
     * 25 min walk, longer than the 21 min the 1 km radius allows at the slowest pace: no offer,
     * even though the car would be there on time for that walk. At a normal pace the same rider
     * gets one. Search relies on this to bound its time window (ADR-0007).
     */
    @Test
    void noPickupOnTimeWhenTheWalkIsSlowerThanTheSlowestPaceAllowed() {
        GeoPoint farFromRoad = new GeoPoint(12.9581, 77.62);
        Instant leave0740 = Instant.parse("2026-12-14T02:40:00Z"); // the car passes ~03:03:35
        RideQuery q = query(farFromRoad, OFFICE, leave0740);

        TripMatcher slow = TripMatcher.v1(new StraightLineWalking(1.0, 0.6), TrafficModel.EMPTY_ROADS);
        TripMatcher normal = TripMatcher.v1(new StraightLineWalking(1.0, 1.3), TrafficModel.EMPTY_ROADS);

        assertRejected(slow.match(eastbound(3), q, NOW), Rejection.NO_PICKUP_ON_TIME);
        assertThat(normal.match(eastbound(3), q, NOW)).isInstanceOf(Offer.class);
    }

    @Test
    void noPickupOnTimeWhenTheDriverComesTooLate() {
        // Rider leaves 08:00 and reaches the road ~08:01; the window closes ~08:31 and the car comes
        // ~08:34. A 120 m radius only reaches points next to the nearest one, where the wait is still ~32 min.
        Instant leave0800 = Instant.parse("2026-12-14T02:30:00Z");
        RideQuery shortWalk = new RideQuery(HOME, OFFICE, leave0800, SearchSettings.defaults().withRadius(120));

        assertRejected(MATCHER.match(eastbound(3), shortWalk, NOW), Rejection.NO_PICKUP_ON_TIME);
    }

    @Test
    void noDropAfterPickup() {
        // The car can only stop west of 77.62, so the last stoppable point is the pickup itself.
        Trip trip = trip(3, road(p -> p.lon() < 77.62, WEST_END, EAST_END));
        assertRejected(MATCHER.match(trip, query(HOME, OFFICE, LEAVE_0832), NOW), Rejection.NO_DROP_AFTER_PICKUP);
    }

    @Test
    void driverGoingTheOtherWay() {
        assertRejected(MATCHER.match(eastbound(3), query(OFFICE, HOME, LEAVE_0832), NOW),
                Rejection.NOT_TOWARDS_DESTINATION);
    }

    @Test
    void belowTheRidersMinimumMatch() {
        GeoPoint beyondTheRoute = new GeoPoint(12.95, 77.80); // the car only gets the rider ~44% there
        assertRejected(MATCHER.match(eastbound(3), query(HOME, beyondTheRoute, LEAVE_0832), NOW),
                Rejection.BELOW_MIN_MATCH);
    }

    @Test
    void carShareTooSmallWhenTheWalkDoesMostOfTheWork() {
        // The road ends at 77.63. The rider starts ~890 m north of the end and is going 1.08 km
        // east of it. With a 900 m radius they can only reach the last ~130 m of road: walk ~890 m,
        // ride at most ~130 m, still 1.08 km away. The car does under half the progress.
        // (With a 1 km radius the matcher finds a pickup ~200 m further back, a 62% car share, and
        // offers it: that is the "try the next pickup" rule working.)
        Trip shortRoad = trip(3, WEST_END, new GeoPoint(12.95, 77.63));
        GeoPoint start = new GeoPoint(12.958, 77.63);
        GeoPoint destination = new GeoPoint(12.95, 77.64);
        SearchSettings anyMatch = SearchSettings.defaults().withMinMatch(0).withRadius(900)
                .withWindow(Duration.ofMinutes(60), Duration.ofMinutes(60));

        assertRejected(MATCHER.match(shortRoad, new RideQuery(start, destination, LEAVE_0832, anyMatch), NOW),
                Rejection.CAR_SHARE_TOO_SMALL);
    }
}
