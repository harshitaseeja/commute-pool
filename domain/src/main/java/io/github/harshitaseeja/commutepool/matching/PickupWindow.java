package io.github.harshitaseeja.commutepool.matching;

import java.time.Instant;
import java.util.Objects;

/**
 * When a driver may be at a pickup for a query to accept them, from {@code earliest} to
 * {@code latest} inclusive ({@link RideQuery#pickupWindow}). Empty when {@code earliest} is after
 * {@code latest}: the whole window has already passed.
 */
public record PickupWindow(Instant earliest, Instant latest) {

    public PickupWindow {
        Objects.requireNonNull(earliest, "earliest");
        Objects.requireNonNull(latest, "latest");
    }

    public boolean isEmpty() {
        return earliest.isAfter(latest);
    }

    public boolean contains(Instant t) {
        return !t.isBefore(earliest) && !t.isAfter(latest);
    }
}
