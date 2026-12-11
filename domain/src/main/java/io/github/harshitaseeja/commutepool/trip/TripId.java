package io.github.harshitaseeja.commutepool.trip;

import java.util.Objects;
import java.util.UUID;

/**
 * A trip's identity. Wrapping the UUID in its own type means the compiler stops us from passing
 * a booking id where a trip id is expected, which a bare {@code UUID} would allow.
 */
public record TripId(UUID value) {

    public TripId {
        Objects.requireNonNull(value, "value");
    }
}
