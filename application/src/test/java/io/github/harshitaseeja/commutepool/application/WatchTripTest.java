package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.RiderUpdate;
import io.github.harshitaseeja.commutepool.live.Watcher;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingNotFoundException;
import io.github.harshitaseeja.commutepool.trip.Route;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WatchTripTest {

    private final LiveTripsFixture f = new LiveTripsFixture();

    @Test
    void onlyTheRiderWhoBookedCanWatch() {
        assertThatThrownBy(() -> f.watchTrip.open(f.tripId, f.bookingId, new RiderId(UUID.randomUUID())))
                .isInstanceOf(NotYourBookingException.class);
        assertThatThrownBy(() -> f.watchTrip.open(f.tripId, new BookingId(UUID.randomUUID()), f.rider))
                .isInstanceOf(BookingNotFoundException.class);
        assertThatThrownBy(() -> f.watchTrip.open(Fixtures.tripId(), f.bookingId, f.rider))
                .isInstanceOf(BookingNotFoundException.class);
    }

    @Test
    void beforeTheStartTheRiderWaits() {
        Watcher watcher = f.watchTrip.open(f.tripId, f.bookingId, f.rider);

        assertThat(f.watchTrip.current(watcher)).isEqualTo(new RiderUpdate.NotStarted(DEPARTURE, false));
    }

    @Test
    void aNewWatcherSeesTheLatestPositionAtOnce() {
        f.startTrip.start(f.tripId, DRIVER);
        Route route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(java.time.Duration.ofSeconds(100));
        f.reportPosition.report(f.tripId, DRIVER, route.position(20), f.clock.instant());

        RiderUpdate update = f.watchTrip.current(f.watchTrip.open(f.tripId, f.bookingId, f.rider));

        assertThat(update).isInstanceOfSatisfying(RiderUpdate.Visible.class,
                v -> assertThat(v.position()).isEqualTo(route.position(20)));
    }

    @Test
    void followsTheEventsThroughToTheDrop() {
        Watcher watcher = f.watchTrip.open(f.tripId, f.bookingId, f.rider);
        f.startTrip.start(f.tripId, DRIVER);
        Route route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(java.time.Duration.ofSeconds(1_000));
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.toIndex()), f.clock.instant());

        LiveEvent.Moved atDrop = f.feed.of(LiveEvent.Moved.class).getLast();

        assertThat(f.watchTrip.after(watcher, atDrop).update())
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.DROPPED));
    }

    @Test
    void aLostBoardingEventIsCaughtUpFromTheDatabaseBeforeEndingTheView() {
        Watcher watcher = f.watchTrip.open(f.tripId, f.bookingId, f.rider);
        f.startTrip.start(f.tripId, DRIVER);
        Route route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(java.time.Duration.ofSeconds(200));
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.fromIndex()), f.clock.instant());
        f.boarding.board(f.tripId, f.bookingId, DRIVER, f.booking.pin()); // its event never reaches this watcher
        f.clock.advance(java.time.Duration.ofSeconds(60));
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.fromIndex() + 12), f.clock.instant());
        LiveEvent.Moved past = f.feed.of(LiveEvent.Moved.class).getLast();

        WatchTrip.View view = f.watchTrip.after(watcher, past);

        assertThat(view.watcher().status()).isEqualTo(io.github.harshitaseeja.commutepool.trip.BookingStatus.BOARDED);
        assertThat(view.update()).isInstanceOf(RiderUpdate.Visible.class);
    }

    @Test
    void aRiderLeftBehindStopsSeeingTheCar() {
        Watcher watcher = f.watchTrip.open(f.tripId, f.bookingId, f.rider);
        f.startTrip.start(f.tripId, DRIVER);
        Route route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(java.time.Duration.ofSeconds(300));
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.fromIndex() + 12), f.clock.instant());

        WatchTrip.View view = f.watchTrip.after(watcher, f.feed.of(LiveEvent.Moved.class).getLast());

        assertThat(view.update()).isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.PICKUP_MISSED));
    }

    @Test
    void waitingForTheStartReadsNothing() {
        Watcher watcher = f.watchTrip.open(f.tripId, f.bookingId, f.rider);
        int loads = f.trips.loads;

        f.watchTrip.current(watcher);
        f.watchTrip.current(watcher);

        assertThat(f.trips.loads).isEqualTo(loads);
    }
}
