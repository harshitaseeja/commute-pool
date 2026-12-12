package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What a rider sees, rule by rule (framing §8.3, §8.4). */
class RiderViewTest {

    private static final Instant DEPARTURE = TestTrips.DEPARTURE;
    private static final SeatInterval STRETCH = new SeatInterval(100, 180); // pickup ~5 km in, drop ~9 km

    private final Trip trip = TestTrips.eastbound(2);
    /** A zone around the driver's start: the first ~400 m are hidden. */
    private final PrivacyZone home = new PrivacyZone(trip.route().position(0), 400);
    private final Watcher watcher = new Watcher(trip.id(), TestIds.bookingId(), STRETCH, BookingStatus.CONFIRMED, DEPARTURE, true);

    private LiveTrip started() {
        trip.start(trip.driverId(), DEPARTURE);
        return LiveTrip.of(trip, List.of(home), TrafficModel.EMPTY_ROADS);
    }

    private LiveEvent.Moved fixAt(LiveTrip live, int index, Instant at) {
        return LiveEvent.Moved.of(trip.id(), live.locate(trip.route().position(index), at, null));
    }

    @Test
    void beforeTheStartRidersWaitAndAreToldWhenTheDriverIsLate() {
        RiderUpdate onTime = RiderView.render(watcher, null, null, DEPARTURE.plus(RiderView.LATE_START_NOTICE));
        RiderUpdate late = RiderView.render(watcher, null, null, DEPARTURE.plus(RiderView.LATE_START_NOTICE).plusSeconds(1));

        assertThat(onTime).isEqualTo(new RiderUpdate.NotStarted(DEPARTURE, false));
        assertThat(late).isEqualTo(new RiderUpdate.NotStarted(DEPARTURE, true));
    }

    @Test
    void insideThePrivacyZoneOnlyACoarseCountdown() {
        LiveTrip live = started();
        LiveEvent.Moved inZone = fixAt(live, 2, DEPARTURE.plusSeconds(10));

        RiderUpdate update = RiderView.render(watcher, live, inZone, DEPARTURE.plusSeconds(10));

        // pickup at ~5 km, 10 m/s, so ~490 s away: "~10 min", a multiple of 5, never exact.
        assertThat(inZone.shownPosition()).isEmpty();
        assertThat(update).isEqualTo(new RiderUpdate.Hidden(10, false));
    }

    @Test
    void movingInsideTheZoneDoesNotMoveTheCountdown() {
        LiveTrip live = started();
        Instant now = DEPARTURE.plusSeconds(60);

        RiderUpdate atTheDoor = RiderView.render(watcher, live, fixAt(live, 0, now), now);
        RiderUpdate atTheEdge = RiderView.render(watcher, live, fixAt(live, 7, now), now);

        assertThat(atTheEdge).isEqualTo(atTheDoor);
    }

    @Test
    void beforeTheFirstFixTheCountdownRunsFromTheStart() {
        LiveTrip live = started();

        assertThat(RiderView.render(watcher, live, null, DEPARTURE)).isEqualTo(new RiderUpdate.Hidden(10, false));
    }

    @Test
    void outsideTheZoneTheCarIsShownWithEtasAndANavigationHint() {
        LiveTrip live = started();
        Instant at = DEPARTURE.plusSeconds(200);
        LiveEvent.Moved fix = fixAt(live, 40, at);

        RiderUpdate.Visible v = (RiderUpdate.Visible) RiderView.render(watcher, live, fix, at);

        assertThat(v.position()).isEqualTo(trip.route().position(40));
        assertThat(v.pickupEta()).isEqualTo(live.etaAt(100, fix));
        assertThat(v.dropEta()).isEqualTo(live.etaAt(180, fix));
        assertThat(v.navigation().destination()).isEqualTo(trip.route().position(100));
        assertThat(v.navigation().waypoint()).isNotNull();
    }

    @Test
    void onceBoardedNoPickupEtaOrHint() {
        LiveTrip live = started();
        Watcher boarded = watcher.after(new LiveEvent.BookingChanged(trip.id(), watcher.bookingId(), BookingStatus.BOARDED));
        LiveEvent.Moved fix = fixAt(live, 120, DEPARTURE.plusSeconds(600));

        RiderUpdate.Visible v = (RiderUpdate.Visible) RiderView.render(boarded, live, fix, DEPARTURE.plusSeconds(600));

        assertThat(v.boarded()).isTrue();
        assertThat(v.pickupEta()).isNull();
        assertThat(v.navigation()).isNull();
    }

    @Test
    void sharingEndsAtTheDropAndForANoShow() {
        LiveTrip live = started();
        LiveEvent.Moved atDrop = fixAt(live, 180, DEPARTURE.plusSeconds(900));
        Watcher noShow = watcher.after(new LiveEvent.BookingChanged(trip.id(), watcher.bookingId(), BookingStatus.NO_SHOW));

        assertThat(RiderView.render(watcher, live, atDrop, DEPARTURE.plusSeconds(900)))
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.DROPPED));
        assertThat(RiderView.render(noShow, live, null, DEPARTURE))
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.NO_SHOW));
    }

    @Test
    void aRiderWhoNeverBoardedStopsSeeingTheCarOncePastThePickup() {
        LiveTrip live = started();
        Instant now = DEPARTURE.plusSeconds(600);
        int justPast = 100 + (int) (RiderView.PAST_PICKUP_METERS / 50) - 1; // waiting at the curb, GPS jitter
        int wellPast = 100 + (int) (RiderView.PAST_PICKUP_METERS / 50) + 1;

        assertThat(RiderView.render(watcher, live, fixAt(live, justPast, now), now)).isInstanceOf(RiderUpdate.Visible.class);
        assertThat(RiderView.render(watcher, live, fixAt(live, wellPast, now), now))
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.PICKUP_MISSED));
    }

    @Test
    void aRiderOutsideTheCarNeverSeesAnEndFromAHiddenMove() {
        LiveTrip live = started();
        Watcher waitingInsideTheZone = new Watcher(trip.id(), TestIds.bookingId(), new SeatInterval(2, 6),
                BookingStatus.CONFIRMED, DEPARTURE, true);
        Instant now = DEPARTURE.plusSeconds(60);

        RiderUpdate update = RiderView.render(waitingInsideTheZone, live, fixAt(live, 7, now), now);

        assertThat(update).isInstanceOf(RiderUpdate.Hidden.class);
    }

    @Test
    void aRiderInTheCarIsDroppedEvenInsideAZone() {
        LiveTrip live = started();
        Watcher droppedInsideTheZone = new Watcher(trip.id(), TestIds.bookingId(), new SeatInterval(2, 6),
                BookingStatus.BOARDED, DEPARTURE, true);
        Instant now = DEPARTURE.plusSeconds(60);

        RiderUpdate update = RiderView.render(droppedInsideTheZone, live, fixAt(live, 7, now), now);

        assertThat(update).isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.DROPPED));
    }

    @Test
    void aTripLongOverEndsWhateverTheLastReport() {
        LiveTrip live = started();
        Instant over = RiderView.tripOver(live).plusSeconds(1);

        assertThat(RiderView.render(watcher, live, null, over))
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.TRIP_OVER));
        assertThat(RiderView.render(watcher, live, null, over.minusSeconds(2))).isInstanceOf(RiderUpdate.Hidden.class);
    }

    @Test
    void aStartOrAMoveMarksTheWatcherStarted() {
        Watcher waiting = new Watcher(trip.id(), TestIds.bookingId(), STRETCH, BookingStatus.CONFIRMED, DEPARTURE, false);

        assertThat(waiting.after(new LiveEvent.Started(trip.id(), DEPARTURE)).started()).isTrue();
        assertThat(waiting.after(new LiveEvent.Moved(trip.id(), DEPARTURE, 3, null)).started()).isTrue();
    }

    @Test
    void anotherRidersBookingChangeIsIgnored() {
        Watcher same = watcher.after(new LiveEvent.BookingChanged(trip.id(), TestIds.bookingId(), BookingStatus.NO_SHOW));

        assertThat(same).isSameAs(watcher);
    }

    @Test
    void hiddenEventsCarryNoPosition() {
        LiveTrip live = started();
        PositionFix inZone = live.locate(trip.route().position(2), DEPARTURE, null);
        GeoPoint outside = Distance.moved(home.centre(), Math.PI / 2, 1_000);

        assertThat(inZone.hidden()).isTrue();
        assertThat(LiveEvent.Moved.of(trip.id(), inZone).shownPosition()).isEmpty();
        assertThat(live.hides(outside)).isFalse();
    }

    @Test
    void countdownRoundsUpToFiveMinuteSteps() {
        Instant now = DEPARTURE;
        assertThat(RiderView.coarseMinutes(now.minusSeconds(60), now)).isEqualTo(5);
        assertThat(RiderView.coarseMinutes(now.plusSeconds(1), now)).isEqualTo(5);
        assertThat(RiderView.coarseMinutes(now.plusSeconds(300), now)).isEqualTo(5);
        assertThat(RiderView.coarseMinutes(now.plusSeconds(301), now)).isEqualTo(10);
    }
}
