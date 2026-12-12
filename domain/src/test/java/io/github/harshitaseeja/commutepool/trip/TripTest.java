package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripTest {

    private static final Instant NOW = Instant.parse("2026-12-14T02:00:00Z");
    private static final Instant DURING_TRIP = TestTrips.DEPARTURE.plusSeconds(600);
    private static final Route ROUTE = TestTrips.routeOfPoints(11); // indices 0..10

    private static Trip restore(int seats, List<Booking> bookings) {
        return Trip.restore(new Trip.Stored(TestIds.tripId(), TestIds.driverId(), ROUTE, TestTrips.DEPARTURE, seats,
                null, bookings), NOW);
    }

    private static Trip trip(int seats) {
        return Trip.publish(TestIds.tripId(), TestIds.driverId(), ROUTE, TestTrips.DEPARTURE, seats);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Trip.MAX_SEATS + 1})
    void capacityMustBeOneToSix(int seats) {
        assertThatThrownBy(() -> trip(seats)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void newTripHasNoBookings() {
        assertThat(trip(3).bookings()).isEmpty();
    }

    @Test
    void bookingIsConfirmedAndBelongsToTheTrip() {
        Trip trip = trip(3);
        RiderId rider = TestIds.riderId();

        Booking booking = trip.book(TestIds.bookingId(), rider, new SeatInterval(2, 7), 2, TestIds.pin(), NOW);

        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.riderId()).isEqualTo(rider);
        assertThat(booking.seats()).isEqualTo(2);
        assertThat(trip.bookings()).containsExactly(booking);
    }

    @Test
    void lastSeatCanBeBookedOnlyOnce() {
        Trip trip = trip(1);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 6), 1, TestIds.pin(), NOW);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(4, 9), 1, TestIds.pin(), NOW))
                .isInstanceOf(NoSeatsLeftException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void seatIsReusedWhereOneRiderGetsOffAndTheNextGetsOn() {
        Trip trip = trip(1);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, TestIds.pin(), NOW);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 10), 1, TestIds.pin(), NOW);
        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void stretchMustBeOnTheRoute() {
        assertThatThrownBy(() -> trip(3).book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 11), 1, TestIds.pin(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stretchMustStartAndEndWhereACarCanStop() {
        Route noStopAtPoint5 = Route.densify(ROUTE.points().stream()
                        .map(p -> new Vertex(p.point(), p.freeFlowSeconds())).toList(), 1_000,
                point -> !point.equals(ROUTE.point(5).point()));
        Trip trip = Trip.publish(TestIds.tripId(), TestIds.driverId(), noStopAtPoint5, TestTrips.DEPARTURE, 3);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 8), 1, TestIds.pin(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(2, 5), 1, TestIds.pin(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void retryOfTheSameRequestReturnsTheExistingBooking() {
        Trip trip = trip(1);
        BookingId id = TestIds.bookingId();
        RiderId rider = TestIds.riderId();
        Booking first = trip.book(id, rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        // The car is now full on 0-5; a retry must not be refused as "no seats" or booked twice.
        Booking retry = trip.book(id, rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        assertThat(retry).isSameAs(first);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void bookingIdReusedForADifferentRequestIsRefused() {
        Trip trip = trip(3);
        BookingId id = TestIds.bookingId();
        trip.book(id, TestIds.riderId(), new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        assertThatThrownBy(() -> trip.book(id, TestIds.riderId(), new SeatInterval(0, 5), 1, TestIds.pin(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void aRiderHasOneActiveBookingPerTrip() {
        Trip trip = trip(4);
        RiderId rider = TestIds.riderId();
        trip.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), rider, new SeatInterval(6, 9), 1, TestIds.pin(), NOW))
                .as("even on a stretch that doesn't overlap").isInstanceOf(RiderAlreadyBookedException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void theRiderCanStillRetryTheirOwnBooking() {
        Trip trip = trip(4);
        RiderId rider = TestIds.riderId();
        BookingId id = TestIds.bookingId();
        Booking first = trip.book(id, rider, new SeatInterval(0, 5), 2, TestIds.pin(), NOW);

        assertThat(trip.book(id, rider, new SeatInterval(0, 5), 2, TestIds.pin(), NOW)).isSameAs(first);
    }

    @Test
    void aNoShowDoesNotStopTheRiderBookingAgain() {
        Trip trip = trip(2);
        RiderId rider = TestIds.riderId();
        Booking missed = trip.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);
        TestTrips.markNoShow(trip, missed.id());

        trip.book(TestIds.bookingId(), rider, new SeatInterval(6, 9), 1, TestIds.pin(), DURING_TRIP);

        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void otherRidersAndOtherTripsAreUnaffected() {
        RiderId rider = TestIds.riderId();
        Trip one = trip(2);
        Trip other = trip(2);
        one.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        other.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, TestIds.pin(), NOW);
        one.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, TestIds.pin(), NOW);

        assertThat(one.bookings()).hasSize(2);
        assertThat(other.bookings()).hasSize(1);
    }

    @Test
    void restoreRefusesARiderWithTwoActiveBookings() {
        RiderId rider = TestIds.riderId();
        List<Booking> twice = List.of(
                Booking.restore(TestIds.bookingId(), rider, new SeatInterval(0, 3), 1, TestIds.pin(), BookingStatus.CONFIRMED, null, 0),
                Booking.restore(TestIds.bookingId(), rider, new SeatInterval(5, 8), 1, TestIds.pin(), BookingStatus.CONFIRMED, null, 0));

        assertThatThrownBy(() -> restore(3, twice))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void noShowFreesTheSeat() {
        Trip trip = trip(1);
        Booking missed = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1, TestIds.pin(), NOW);

        TestTrips.markNoShow(trip, missed.id());

        assertThat(missed.status()).isEqualTo(BookingStatus.NO_SHOW);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(3, 8), 1, TestIds.pin(), NOW);
        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void noShowOnlyOnce() {
        Trip trip = trip(1);
        Booking missed = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1, TestIds.pin(), NOW);
        TestTrips.markNoShow(trip, missed.id());

        assertThatThrownBy(() -> TestTrips.markNoShow(trip, missed.id())).isInstanceOf(TripRuleException.class);
    }

    @Test
    void restoreRechecksTheSeatRule() {
        List<Booking> oversold = List.of(
                Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, TestIds.pin(), BookingStatus.CONFIRMED, null, 0),
                Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(2, 7), 1, TestIds.pin(), BookingStatus.CONFIRMED, null, 0));

        assertThatThrownBy(() -> restore(1, oversold))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void restoreRejectsTheSameBookingTwice() {
        Booking once = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1,
                TestIds.pin(), BookingStatus.CONFIRMED, null, 0);

        assertThatThrownBy(() -> restore(3, List.of(once, once)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void restoreKeepsNoShowsWithoutCountingTheirSeats() {
        Booking noShow = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1,
                TestIds.pin(), BookingStatus.NO_SHOW, null, 0);
        Trip trip = restore(1, List.of(noShow));

        assertThat(trip.seatMap(NOW).hasRoomAt(4, 1)).isTrue();
        assertThat(trip.bookings()).containsExactly(noShow);
    }

    @Test
    void restoreRejectsStretchesOffTheRoute() {
        Booking offRoute = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 20), 1,
                TestIds.pin(), BookingStatus.CONFIRMED, null, 0);

        assertThatThrownBy(() -> restore(3, List.of(offRoute)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bookingsAreASnapshotThatCannotBeChanged() {
        Trip trip = trip(2);
        List<Booking> before = trip.bookings();
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 1), 1, TestIds.pin(), NOW);

        assertThat(before).isEmpty();
        assertThatThrownBy(() -> trip.bookings().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void tripsAndBookingsAreEqualByIdOnly() {
        TripId id = TestIds.tripId();
        Trip a = Trip.publish(id, TestIds.driverId(), ROUTE, TestTrips.DEPARTURE, 1);
        Trip b = Trip.publish(id, TestIds.driverId(), ROUTE, TestTrips.DEPARTURE.plusSeconds(60), 4);
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);

        BookingId bookingId = TestIds.bookingId();
        Booking x = Booking.restore(bookingId, TestIds.riderId(), new SeatInterval(0, 1), 1, TestIds.pin(), BookingStatus.CONFIRMED, null, 0);
        Booking y = Booking.restore(bookingId, TestIds.riderId(), new SeatInterval(2, 3), 2, TestIds.pin(), BookingStatus.NO_SHOW, null, 0);
        assertThat(x).isEqualTo(y).hasSameHashCodeAs(y);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, Trip.MAX_SEATS + 1})
    void bookingSeatsMustBeOneToSix(int seats) {
        assertThatThrownBy(() -> trip(6).book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 1), seats, TestIds.pin(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
