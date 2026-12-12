package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripTest {

    private static final Instant NOW = Instant.parse("2026-12-14T02:00:00Z");
    private static final Instant DURING_TRIP = TestTrips.DEPARTURE.plusSeconds(600);
    private static final Route ROUTE = TestTrips.routeOfPoints(11); // indices 0..10

    private static Trip trip(int seats) {
        return Trip.publish(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, seats);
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

        Booking booking = trip.book(TestIds.bookingId(), rider, new SeatInterval(2, 7), 2, NOW);

        assertThat(booking.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(booking.riderId()).isEqualTo(rider);
        assertThat(booking.seats()).isEqualTo(2);
        assertThat(trip.bookings()).containsExactly(booking);
    }

    @Test
    void lastSeatCanBeBookedOnlyOnce() {
        Trip trip = trip(1);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 6), 1, NOW);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(4, 9), 1, NOW))
                .isInstanceOf(NoSeatsLeftException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void seatIsReusedWhereOneRiderGetsOffAndTheNextGetsOn() {
        Trip trip = trip(1);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, NOW);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 10), 1, NOW);
        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void stretchMustBeOnTheRoute() {
        assertThatThrownBy(() -> trip(3).book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 11), 1, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stretchMustStartAndEndWhereACarCanStop() {
        Route noStopAtPoint5 = Route.densify(ROUTE.points().stream()
                        .map(p -> new Vertex(p.point(), p.freeFlowSeconds())).toList(), 1_000,
                point -> !point.equals(ROUTE.point(5).point()));
        Trip trip = Trip.publish(TestIds.tripId(), noStopAtPoint5, TestTrips.DEPARTURE, 3);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 8), 1, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(2, 5), 1, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void retryOfTheSameRequestReturnsTheExistingBooking() {
        Trip trip = trip(1);
        BookingId id = TestIds.bookingId();
        RiderId rider = TestIds.riderId();
        Booking first = trip.book(id, rider, new SeatInterval(0, 5), 1, NOW);

        // The car is now full on 0-5; a retry must not be refused as "no seats" or booked twice.
        Booking retry = trip.book(id, rider, new SeatInterval(0, 5), 1, NOW);

        assertThat(retry).isSameAs(first);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void bookingIdReusedForADifferentRequestIsRefused() {
        Trip trip = trip(3);
        BookingId id = TestIds.bookingId();
        trip.book(id, TestIds.riderId(), new SeatInterval(0, 5), 1, NOW);

        assertThatThrownBy(() -> trip.book(id, TestIds.riderId(), new SeatInterval(0, 5), 1, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void aRiderHasOneActiveBookingPerTrip() {
        Trip trip = trip(4);
        RiderId rider = TestIds.riderId();
        trip.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, NOW);

        assertThatThrownBy(() -> trip.book(TestIds.bookingId(), rider, new SeatInterval(6, 9), 1, NOW))
                .as("even on a stretch that doesn't overlap").isInstanceOf(RiderAlreadyBookedException.class);
        assertThat(trip.bookings()).hasSize(1);
    }

    @Test
    void theRiderCanStillRetryTheirOwnBooking() {
        Trip trip = trip(4);
        RiderId rider = TestIds.riderId();
        BookingId id = TestIds.bookingId();
        Booking first = trip.book(id, rider, new SeatInterval(0, 5), 2, NOW);

        assertThat(trip.book(id, rider, new SeatInterval(0, 5), 2, NOW)).isSameAs(first);
    }

    @Test
    void aNoShowDoesNotStopTheRiderBookingAgain() {
        Trip trip = trip(2);
        RiderId rider = TestIds.riderId();
        Booking missed = trip.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, NOW);
        trip.markNoShow(missed.id(), DURING_TRIP);

        trip.book(TestIds.bookingId(), rider, new SeatInterval(6, 9), 1, DURING_TRIP);

        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void otherRidersAndOtherTripsAreUnaffected() {
        RiderId rider = TestIds.riderId();
        Trip one = trip(2);
        Trip other = trip(2);
        one.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, NOW);

        other.book(TestIds.bookingId(), rider, new SeatInterval(0, 5), 1, NOW);
        one.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, NOW);

        assertThat(one.bookings()).hasSize(2);
        assertThat(other.bookings()).hasSize(1);
    }

    @Test
    void restoreRefusesARiderWithTwoActiveBookings() {
        RiderId rider = TestIds.riderId();
        List<Booking> twice = List.of(
                Booking.restore(TestIds.bookingId(), rider, new SeatInterval(0, 3), 1, BookingStatus.CONFIRMED),
                Booking.restore(TestIds.bookingId(), rider, new SeatInterval(5, 8), 1, BookingStatus.CONFIRMED));

        assertThatThrownBy(() -> Trip.restore(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, 3, twice, NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void noShowFreesTheSeat() {
        Trip trip = trip(1);
        Booking missed = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1, NOW);

        trip.markNoShow(missed.id(), DURING_TRIP);

        assertThat(missed.status()).isEqualTo(BookingStatus.NO_SHOW);
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(3, 8), 1, NOW);
        assertThat(trip.bookings()).hasSize(2);
    }

    @Test
    void noShowOnlyOnce() {
        Trip trip = trip(1);
        Booking missed = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1, NOW);
        trip.markNoShow(missed.id(), DURING_TRIP);

        assertThatThrownBy(() -> trip.markNoShow(missed.id(), DURING_TRIP)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void noShowNotBeforeTheTripDeparts() {
        Trip trip = trip(1);
        Booking booked = trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1, NOW);

        assertThatThrownBy(() -> trip.markNoShow(booked.id(), TestTrips.DEPARTURE.minusSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(booked.status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void noShowForAnUnknownBookingFails() {
        assertThatThrownBy(() -> trip(1).markNoShow(TestIds.bookingId(), DURING_TRIP))
                .isInstanceOf(NoSuchElementException.class);
    }

    @Test
    void restoreRechecksTheSeatRule() {
        List<Booking> oversold = List.of(
                Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1, BookingStatus.CONFIRMED),
                Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(2, 7), 1, BookingStatus.CONFIRMED));

        assertThatThrownBy(() -> Trip.restore(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, 1, oversold, NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void restoreRejectsTheSameBookingTwice() {
        Booking once = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 5), 1,
                BookingStatus.CONFIRMED);

        assertThatThrownBy(() -> Trip.restore(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, 3, List.of(once, once), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void restoreKeepsNoShowsWithoutCountingTheirSeats() {
        Booking noShow = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 10), 1,
                BookingStatus.NO_SHOW);
        Trip trip = Trip.restore(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, 1, List.of(noShow), NOW);

        assertThat(trip.seatMap(NOW).hasRoomAt(4, 1)).isTrue();
        assertThat(trip.bookings()).containsExactly(noShow);
    }

    @Test
    void restoreRejectsStretchesOffTheRoute() {
        Booking offRoute = Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(5, 20), 1,
                BookingStatus.CONFIRMED);

        assertThatThrownBy(() -> Trip.restore(TestIds.tripId(), ROUTE, TestTrips.DEPARTURE, 3, List.of(offRoute), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bookingsAreASnapshotThatCannotBeChanged() {
        Trip trip = trip(2);
        List<Booking> before = trip.bookings();
        trip.book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 1), 1, NOW);

        assertThat(before).isEmpty();
        assertThatThrownBy(() -> trip.bookings().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void tripsAndBookingsAreEqualByIdOnly() {
        TripId id = TestIds.tripId();
        Trip a = Trip.publish(id, ROUTE, TestTrips.DEPARTURE, 1);
        Trip b = Trip.publish(id, ROUTE, TestTrips.DEPARTURE.plusSeconds(60), 4);
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);

        BookingId bookingId = TestIds.bookingId();
        Booking x = Booking.restore(bookingId, TestIds.riderId(), new SeatInterval(0, 1), 1, BookingStatus.CONFIRMED);
        Booking y = Booking.restore(bookingId, TestIds.riderId(), new SeatInterval(2, 3), 2, BookingStatus.NO_SHOW);
        assertThat(x).isEqualTo(y).hasSameHashCodeAs(y);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, Trip.MAX_SEATS + 1})
    void bookingSeatsMustBeOneToSix(int seats) {
        assertThatThrownBy(() -> trip(6).book(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(0, 1), seats, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
