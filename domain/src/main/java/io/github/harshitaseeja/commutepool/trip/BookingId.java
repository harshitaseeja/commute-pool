package io.github.harshitaseeja.commutepool.trip;

import java.util.Objects;
import java.util.UUID;

/** A booking's identity. */
public record BookingId(UUID value) {

    public BookingId {
        Objects.requireNonNull(value, "value");
    }
}
