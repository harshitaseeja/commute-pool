package io.github.harshitaseeja.commutepool.application;

/**
 * How many bookings one rider may hold at once (framing §10: the shared demo caps visitors at 3).
 * {@link #NONE} for a real service.
 */
public record BookingLimit(int maxActivePerRider) {

    public static final BookingLimit NONE = new BookingLimit(0);

    public BookingLimit {
        if (maxActivePerRider < 0) {
            throw new IllegalArgumentException("max active bookings must be >= 0: " + maxActivePerRider);
        }
    }

    public boolean limited() {
        return maxActivePerRider > 0;
    }
}
