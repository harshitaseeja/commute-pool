package io.github.harshitaseeja.commutepool.trip;

import java.io.Serial;

/**
 * Thrown when a booking doesn't fit: someone else took the seats between search and booking.
 * Search results can be stale, so this is the expected outcome of losing a race for the last seat;
 * the API turns it into "409 Conflict".
 */
public final class NoSeatsLeftException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    NoSeatsLeftException(TripId tripId, SeatInterval interval, int seats) {
        super(seats + (seats == 1 ? " seat is" : " seats are") + " no longer free between route points "
                + interval.fromIndex() + " and " + interval.toIndex() + " of trip " + tripId.value() + "; search again");
    }
}
