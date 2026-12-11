package io.github.harshitaseeja.commutepool.trip;

/**
 * The stretch of a route a rider holds seats for: the half-open interval
 * {@code [fromIndex, toIndex)} of route point indices.
 *
 * <p>Half-open means the rider holds the seat at the pickup point but no longer at the drop point.
 * So a rider dropped at Silk Board and another picked up at Silk Board do not overlap, and the seat
 * is reused, the way railways sell seats station to station. Indices are integers, so "the same
 * point" is an exact comparison (ADR-0002).
 */
public record SeatInterval(int fromIndex, int toIndex) {

    public SeatInterval {
        if (fromIndex < 0) {
            throw new IllegalArgumentException("fromIndex must be >= 0: " + fromIndex);
        }
        if (toIndex <= fromIndex) {
            throw new IllegalArgumentException("toIndex must be after fromIndex: " + fromIndex + " .. " + toIndex);
        }
    }

    /** True if {@code index} is inside this interval: from inclusive, to exclusive. */
    public boolean covers(int index) {
        return fromIndex <= index && index < toIndex;
    }
}
