package io.github.harshitaseeja.commutepool.trip;

/** The trip has no booking with this id. */
public class BookingNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public BookingNotFoundException(TripId trip, BookingId booking) {
        super("no booking " + booking.value() + " on trip " + trip.value());
    }
}
