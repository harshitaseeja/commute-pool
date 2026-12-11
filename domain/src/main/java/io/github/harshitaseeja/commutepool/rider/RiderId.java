package io.github.harshitaseeja.commutepool.rider;

import java.util.Objects;
import java.util.UUID;

/** A rider's identity. */
public record RiderId(UUID value) {

    public RiderId {
        Objects.requireNonNull(value, "value");
    }
}
