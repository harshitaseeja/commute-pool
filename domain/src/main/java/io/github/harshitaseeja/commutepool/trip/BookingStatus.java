package io.github.harshitaseeja.commutepool.trip;

/**
 * Where a booking is in its life.
 *
 * <p>Whether a status holds a seat is decided here and in {@link Booking#occupiesSeatAt} and
 * nowhere else. Later features add statuses, not new seat algorithms (framing §7):
 * {@code CANCELLED} would not hold a seat; {@code PENDING} (driver approval) would, until its
 * lease expires.
 */
public enum BookingStatus {

    /** Booked instantly; holds its seats. */
    CONFIRMED(true),

    /** The driver entered the rider's PIN: the rider is in the car (framing §8.4). */
    BOARDED(true),

    /** The rider did not turn up; the driver marked them after the grace period. */
    NO_SHOW(false);

    private final boolean holdsSeat;

    BookingStatus(boolean holdsSeat) {
        this.holdsSeat = holdsSeat;
    }

    public boolean holdsSeat() {
        return holdsSeat;
    }
}
