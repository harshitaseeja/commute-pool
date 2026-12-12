package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.NotTheDriverException;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;
import io.github.harshitaseeja.commutepool.trip.WrongPinException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RiderBoardingTest {

    private final LiveTripsFixture f = new LiveTripsFixture();
    private Route route;

    private void startAndDriveToThePickup() {
        f.startTrip.start(f.tripId, DRIVER);
        route = f.registry.find(f.tripId).orElseThrow().route();
        Instant at = f.clock.instant();
        // ~2 km at 10 m/s: the car reaches the pickup when the schedule says it will.
        f.clock.set(at.plusSeconds(200));
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.fromIndex()), f.clock.instant());
    }

    /** A fresh fix at the pickup, as the phone sends every few seconds while the driver waits. */
    private void stillAtThePickup() {
        f.reportPosition.report(f.tripId, DRIVER, route.position(LiveTripsFixture.STRETCH.fromIndex() + 1), f.clock.instant());
    }

    private BookingStatus storedStatus() {
        return f.trips.findById(f.tripId, f.clock.instant()).orElseThrow().bookings().getFirst().status();
    }

    @Test
    void arrivalNeedsAPositionFirst() {
        f.startTrip.start(f.tripId, DRIVER);

        assertThatThrownBy(() -> f.boarding.arrived(f.tripId, f.bookingId, DRIVER)).isInstanceOf(TripRuleException.class);
    }

    @Test
    void boardingWithTheRidersPinIsStoredAndToldToWatchers() {
        startAndDriveToThePickup();

        f.boarding.board(f.tripId, f.bookingId, DRIVER, f.booking.pin());

        assertThat(storedStatus()).isEqualTo(BookingStatus.BOARDED);
        assertThat(f.feed.of(LiveEvent.BookingChanged.class))
                .containsExactly(new LiveEvent.BookingChanged(f.tripId, f.bookingId, BookingStatus.BOARDED));
    }

    @Test
    void aWrongPinChangesNothing() {
        startAndDriveToThePickup();
        TripPin wrong = new TripPin(f.booking.pin().digits().equals("0000") ? "0001" : "0000");

        assertThatThrownBy(() -> f.boarding.board(f.tripId, f.bookingId, DRIVER, wrong)).isInstanceOf(WrongPinException.class);
        assertThat(storedStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(f.trips.findById(f.tripId, f.clock.instant()).orElseThrow().bookings().getFirst().pinFailures())
                .as("the failure is stored, though the call failed").isEqualTo(1);
        assertThat(f.feed.of(LiveEvent.BookingChanged.class)).isEmpty();
    }

    @Test
    void noShowAfterArrivingAndWaiting() {
        startAndDriveToThePickup();
        f.boarding.arrived(f.tripId, f.bookingId, DRIVER);

        assertThatThrownBy(() -> f.boarding.noShow(f.tripId, f.bookingId, DRIVER)).isInstanceOf(TripRuleException.class);
        f.clock.advance(Trip.NO_SHOW_GRACE.plusSeconds(5));
        stillAtThePickup();
        f.boarding.noShow(f.tripId, f.bookingId, DRIVER);

        assertThat(storedStatus()).isEqualTo(BookingStatus.NO_SHOW);
        assertThat(f.feed.of(LiveEvent.BookingChanged.class)).last()
                .isEqualTo(new LiveEvent.BookingChanged(f.tripId, f.bookingId, BookingStatus.NO_SHOW));
    }

    @Test
    void aDriverWhoStartsEarlyStillWaitsForThePickupTimeTheRiderWasShown() {
        Instant published = f.clock.instant(); // the fixture's clock starts at the departure
        f.clock.set(published.minus(Duration.ofMinutes(10)));
        f.startTrip.start(f.tripId, DRIVER);
        route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(Duration.ofSeconds(200));
        stillAtThePickup();
        f.boarding.arrived(f.tripId, f.bookingId, DRIVER);
        double toPickup = route.point(LiveTripsFixture.STRETCH.fromIndex()).freeFlowSeconds();
        Instant shownAtBooking = published.plusMillis(Math.round(toPickup * 1000));

        f.clock.set(shownAtBooking.plus(Trip.NO_SHOW_GRACE).minusSeconds(1));
        stillAtThePickup();
        assertThatThrownBy(() -> f.boarding.noShow(f.tripId, f.bookingId, DRIVER)).isInstanceOf(TripRuleException.class);

        f.clock.set(shownAtBooking.plus(Trip.NO_SHOW_GRACE));
        stillAtThePickup();
        f.boarding.noShow(f.tripId, f.bookingId, DRIVER);
        assertThat(storedStatus()).isEqualTo(BookingStatus.NO_SHOW);
    }

    @Test
    void anOldFixDoesNotProveTheDriverIsThere() {
        startAndDriveToThePickup();
        f.boarding.arrived(f.tripId, f.bookingId, DRIVER);
        f.clock.advance(RiderBoarding.FRESH_FIX.plus(Trip.NO_SHOW_GRACE)); // phone off, driven away

        assertThatThrownBy(() -> f.boarding.noShow(f.tripId, f.bookingId, DRIVER)).isInstanceOf(TripRuleException.class);
    }

    @Test
    void aStrangerIsRefusedBeforeAnythingElse() {
        f.startTrip.start(f.tripId, DRIVER); // no position yet: a driver would get 409

        assertThatThrownBy(() -> f.boarding.arrived(f.tripId, f.bookingId, new DriverId(UUID.randomUUID())))
                .isInstanceOf(NotTheDriverException.class);
    }

    @Test
    void onlyTheDriver() {
        startAndDriveToThePickup();

        assertThatThrownBy(() -> f.boarding.board(f.tripId, f.bookingId, new DriverId(UUID.randomUUID()), f.booking.pin()))
                .isInstanceOf(NotTheDriverException.class);
    }

    @Test
    void eachChangeLocksTheTripInATransaction() {
        startAndDriveToThePickup();
        int before = f.transactions.count;

        f.boarding.arrived(f.tripId, f.bookingId, DRIVER);
        f.clock.advance(Duration.ofSeconds(1));
        f.boarding.board(f.tripId, f.bookingId, DRIVER, f.booking.pin());

        assertThat(f.transactions.count - before).isEqualTo(2);
    }
}
