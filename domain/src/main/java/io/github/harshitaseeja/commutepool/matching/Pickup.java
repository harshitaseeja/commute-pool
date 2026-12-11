package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.trip.RoutePoint;

import java.time.Instant;
import java.util.Objects;

/** A pickup that works: the rider can walk there and the driver is due inside their window. */
public record Pickup(RoutePoint point, Walk walk, Instant eta) {

    public Pickup {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(walk, "walk");
        Objects.requireNonNull(eta, "eta");
    }
}
