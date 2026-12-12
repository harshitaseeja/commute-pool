package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SeatMapTest {

    private static final Instant NOW = Instant.parse("2026-12-14T02:00:00Z");
    private static final int POINTS = 11; // indices 0..10

    private static Booking booking(int from, int to, int seats, BookingStatus status) {
        return Booking.restore(TestIds.bookingId(), TestIds.riderId(), new SeatInterval(from, to), seats, TestIds.pin(), status, null, 0);
    }

    private static Booking confirmed(int from, int to, int seats) {
        return booking(from, to, seats, BookingStatus.CONFIRMED);
    }

    private static SeatMap map(int capacity, Booking... bookings) {
        return SeatMap.of(List.of(bookings), POINTS, capacity, NOW);
    }

    @Test
    void emptyTripFitsUpToCapacity() {
        SeatInterval stretch = new SeatInterval(0, 10);
        assertThat(map(3).fits(stretch, 3)).isTrue();
        assertThat(map(3).fits(stretch, 4)).isFalse();
    }

    @Test
    void seatIsReusedWhenOneRiderGetsOffWhereTheNextGetsOn() {
        // Capacity 1: rider A rides points 0-5, rider B wants 5-9. Half-open intervals don't overlap.
        assertThat(map(1, confirmed(0, 5, 1)).fits(new SeatInterval(5, 9), 1)).isTrue();
    }

    @Test
    void overlappingStretchesShareTheCar() {
        assertThat(map(1, confirmed(0, 5, 1)).fits(new SeatInterval(4, 9), 1)).isFalse();
        assertThat(map(2, confirmed(0, 5, 1)).fits(new SeatInterval(4, 9), 1)).isTrue();
    }

    @Test
    void onlyTheBusiestPointMatters() {
        // Capacity 3. Two riders on 0-4, one on 6-10: never more than 2 in the car at once.
        SeatMap seats = map(3, confirmed(0, 4, 2), confirmed(6, 10, 1));
        SeatInterval wholeTrip = new SeatInterval(0, 10);
        assertThat(seats.peakLoad(wholeTrip)).isEqualTo(2);
        assertThat(seats.fits(wholeTrip, 1)).isTrue();
        assertThat(seats.fits(wholeTrip, 2)).isFalse();
    }

    @Test
    void busiestPointCanBeInsideTheStretchNotAtItsStart() {
        // The wanted stretch starts empty, but another rider joins at point 3.
        assertThat(map(2, confirmed(3, 8, 2)).fits(new SeatInterval(1, 5), 1)).isFalse();
    }

    @Test
    void multiSeatBookingsCountEverySeat() {
        SeatMap seats = map(4, confirmed(0, 10, 2));
        assertThat(seats.fits(new SeatInterval(2, 4), 2)).isTrue();
        assertThat(seats.fits(new SeatInterval(2, 4), 3)).isFalse();
    }

    @Test
    void noShowsDoNotHoldSeats() {
        assertThat(map(1, booking(0, 10, 1, BookingStatus.NO_SHOW)).fits(new SeatInterval(2, 4), 1)).isTrue();
    }

    @Test
    void furthestDropStopsWhereTheCarFillsUp() {
        SeatMap seats = map(1, confirmed(6, 9, 1));
        assertThat(seats.furthestDrop(2, 1)).isEqualTo(6);  // get off where the other rider gets on
        assertThat(seats.furthestDrop(9, 1)).isEqualTo(10); // after they leave, ride to the end
    }

    @Test
    void furthestDropIsThePickupItselfWhenThereIsNoRoom() {
        assertThat(map(1, confirmed(0, 5, 1)).furthestDrop(2, 1)).isEqualTo(2);
    }

    @Test
    void questionsAboutPointsOffTheRouteFailClearly() {
        SeatMap seats = map(2);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> seats.loadAt(POINTS))
                .isInstanceOf(IndexOutOfBoundsException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> seats.fits(new SeatInterval(5, POINTS), 1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void furthestDropOnAnEmptyCarIsTheEndOfTheRoute() {
        assertThat(map(2).furthestDrop(0, 2)).isEqualTo(POINTS - 1);
    }
}
