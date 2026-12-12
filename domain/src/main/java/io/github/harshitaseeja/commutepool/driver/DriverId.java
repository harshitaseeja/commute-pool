package io.github.harshitaseeja.commutepool.driver;

import java.util.Objects;
import java.util.UUID;

/** A driver's identity. Only the driver of a trip may start it, report its position, board riders. */
public record DriverId(UUID value) {

    public DriverId {
        Objects.requireNonNull(value, "value");
    }
}
