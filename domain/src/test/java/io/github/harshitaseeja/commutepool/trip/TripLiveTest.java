package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Start, arrive, board, no-show: the live-trip rules of framing §8 (ADR-0010). */
class TripLiveTest {

    private static final Instant DEPARTURE = TestTrips.DEPARTURE;
    private static final Instant BOOKED_AT = DEPARTURE.minusSeconds(3_600);
    private static final TripPin PIN = new TripPin("0042");

    private final Trip trip = TestTrips.eastbound(3);
    private final DriverId driver = trip.driverId();
    private final Booking booking = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(10, 100), 1, PIN, BOOKED_AT);
    private final GeoPoint pickup = trip.route().position(10);

    @Test
    void startsWithinTheWindowAndThenEtasCountFromTheStart() {
        Instant late = DEPARTURE.plus(Trip.LATEST_START);

        assertThat(trip.expectedDeparture()).isEqualTo(DEPARTURE);
        assertThat(trip.start(driver, late)).isTrue();

        assertThat(trip.startedAt()).contains(late);
        assertThat(trip.expectedDeparture()).isEqualTo(late);
    }

    @Test
    void startingTwiceIsARetryNotAnError() {
        trip.start(driver, DEPARTURE);

        assertThat(trip.start(driver, DEPARTURE.plusSeconds(60))).isFalse();
        assertThat(trip.startedAt()).contains(DEPARTURE);
    }

    @Test
    void cannotStartTooEarlyOrTooLate() {
        assertThatThrownBy(() -> trip.start(driver, DEPARTURE.minus(Trip.EARLIEST_START).minusSeconds(1)))
                .isInstanceOf(TripRuleException.class);
        assertThatThrownBy(() -> trip.start(driver, DEPARTURE.plus(Trip.LATEST_START).plusSeconds(1)))
                .isInstanceOf(TripRuleException.class);
        assertThat(trip.startedAt()).isEmpty();
    }

    @Test
    void earliestStartIsAllowed() {
        assertThat(trip.start(driver, DEPARTURE.minus(Trip.EARLIEST_START))).isTrue();
    }

    @Test
    void onlyTheDriverMayStartOrActOnBookings() {
        DriverId stranger = TestIds.driverId();

        assertThatThrownBy(() -> trip.start(stranger, DEPARTURE)).isInstanceOf(NotTheDriverException.class);
        trip.start(driver, DEPARTURE);
        assertThatThrownBy(() -> trip.board(booking.id(), stranger, PIN)).isInstanceOf(NotTheDriverException.class);
        assertThatThrownBy(() -> trip.driverArrived(booking.id(), stranger, pickup, DEPARTURE))
                .isInstanceOf(NotTheDriverException.class);
    }

    @Test
    void nothingHappensToBookingsBeforeTheStart() {
        assertThatThrownBy(() -> trip.board(booking.id(), driver, PIN)).isInstanceOf(TripRuleException.class);
        assertThatThrownBy(() -> trip.driverArrived(booking.id(), driver, pickup, DEPARTURE))
                .isInstanceOf(TripRuleException.class);
    }

    @Test
    void boardsWithTheRightPinOnly() {
        trip.start(driver, DEPARTURE);

        assertThat(trip.board(booking.id(), driver, new TripPin("0043"))).isEqualTo(Booking.Boarding.WRONG_PIN);
        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.pinFailures()).isEqualTo(1);

        assertThat(trip.board(booking.id(), driver, PIN)).isEqualTo(Booking.Boarding.BOARDED);
        assertThat(booking.status()).isEqualTo(BookingStatus.BOARDED);
        assertThat(trip.board(booking.id(), driver, PIN)).as("retry").isEqualTo(Booking.Boarding.ALREADY_BOARDED);
    }

    @Test
    void guessingIsLockedAfterFiveWrongPins() {
        trip.start(driver, DEPARTURE);
        for (int i = 0; i < Booking.MAX_PIN_FAILURES; i++) {
            trip.board(booking.id(), driver, new TripPin("9999"));
        }

        assertThatThrownBy(() -> trip.board(booking.id(), driver, PIN)).as("even the right PIN")
                .isInstanceOf(TripRuleException.class);
        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void aBoardedRiderStillHoldsTheirSeats() {
        Trip oneSeat = TestTrips.eastbound(1);
        Booking b = oneSeat.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 50), 1, PIN, BOOKED_AT);
        oneSeat.start(oneSeat.driverId(), DEPARTURE);
        oneSeat.board(b.id(), oneSeat.driverId(), PIN);

        assertThatThrownBy(() -> oneSeat.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(20, 60), 1, PIN, DEPARTURE))
                .isInstanceOf(NoSeatsLeftException.class);
    }

    @Test
    void arrivalNeedsTheDriverAtThePickup() {
        trip.start(driver, DEPARTURE);
        GeoPoint tooFar = Distance.moved(pickup, 0, Trip.AT_PICKUP_METERS + 5);
        GeoPoint nearEnough = Distance.moved(pickup, 0, Trip.AT_PICKUP_METERS - 5);

        assertThatThrownBy(() -> trip.driverArrived(booking.id(), driver, tooFar, DEPARTURE))
                .isInstanceOf(TripRuleException.class);
        trip.driverArrived(booking.id(), driver, nearEnough, DEPARTURE);

        assertThat(booking.driverArrivedAt()).contains(DEPARTURE);
    }

    @Test
    void theFirstArrivalStartsTheGracePeriod() {
        trip.start(driver, DEPARTURE);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE.plusSeconds(120));

        assertThat(booking.driverArrivedAt()).contains(DEPARTURE);
    }

    @Test
    void noShowOnlyAfterArrivingAndWaitingOutTheGrace() {
        trip.start(driver, DEPARTURE);
        Instant graceOver = DEPARTURE.plus(Trip.NO_SHOW_GRACE);

        assertThatThrownBy(() -> trip.markNoShow(booking.id(), driver, pickup, DEPARTURE, graceOver))
                .as("never arrived").isInstanceOf(TripRuleException.class);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE);
        assertThatThrownBy(() -> trip.markNoShow(booking.id(), driver, pickup, DEPARTURE, graceOver.minusSeconds(1)))
                .as("grace not over").isInstanceOf(TripRuleException.class);

        trip.markNoShow(booking.id(), driver, pickup, DEPARTURE, graceOver);
        assertThat(booking.status()).isEqualTo(BookingStatus.NO_SHOW);
    }

    @Test
    void anEarlyDriverWaitsFromTheScheduledPickup() {
        trip.start(driver, DEPARTURE);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE);
        Instant scheduled = DEPARTURE.plusSeconds(600);

        assertThatThrownBy(() -> trip.markNoShow(booking.id(), driver, pickup, scheduled,
                scheduled.plus(Trip.NO_SHOW_GRACE).minusSeconds(1))).isInstanceOf(TripRuleException.class);
        trip.markNoShow(booking.id(), driver, pickup, scheduled, scheduled.plus(Trip.NO_SHOW_GRACE));
        assertThat(booking.status()).isEqualTo(BookingStatus.NO_SHOW);
    }

    @Test
    void noShowNeedsTheDriverStillAtThePickup() {
        trip.start(driver, DEPARTURE);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE);
        GeoPoint drivenOff = Distance.moved(pickup, Math.PI / 2, 500);

        assertThatThrownBy(() -> trip.markNoShow(booking.id(), driver, drivenOff, DEPARTURE, DEPARTURE.plus(Trip.NO_SHOW_GRACE)))
                .isInstanceOf(TripRuleException.class);
    }

    @Test
    void neverANoShowAfterBoarding() {
        trip.start(driver, DEPARTURE);
        trip.driverArrived(booking.id(), driver, pickup, DEPARTURE);
        trip.board(booking.id(), driver, PIN);

        assertThatThrownBy(() -> trip.markNoShow(booking.id(), driver, pickup, DEPARTURE, DEPARTURE.plus(Trip.NO_SHOW_GRACE)))
                .isInstanceOf(TripRuleException.class);
        assertThat(booking.status()).isEqualTo(BookingStatus.BOARDED);
    }

    @Test
    void aNoShowCannotBoard() {
        TestTrips.markNoShow(trip, booking.id());

        assertThatThrownBy(() -> trip.board(booking.id(), driver, PIN)).isInstanceOf(TripRuleException.class);
    }

    @Test
    void unknownBookingIsNotFound() {
        trip.start(driver, DEPARTURE);

        assertThatThrownBy(() -> trip.board(TestIds.bookingId(), driver, PIN)).isInstanceOf(BookingNotFoundException.class);
    }

    @Test
    void restoreKeepsTheStartAndArrival() {
        Booking arrived = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, PIN,
                BookingStatus.CONFIRMED, DEPARTURE, 0);
        Trip restored = Trip.restore(new Trip.Stored(TestIds.tripId(), driver, trip.route(), DEPARTURE, 3,
                DEPARTURE.plusSeconds(30), java.util.List.of(arrived)), DEPARTURE);

        assertThat(restored.startedAt()).contains(DEPARTURE.plusSeconds(30));
        assertThat(restored.bookings().getFirst().driverArrivedAt()).contains(DEPARTURE);
    }
}
