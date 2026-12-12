package io.github.harshitaseeja.commutepool.geo;

import io.github.harshitaseeja.commutepool.common.Checks;

import java.util.Objects;

/**
 * Every point within {@code radiusMeters} of {@code centre}, by straight line ({@link Distance}).
 *
 * <p>Search uses two of these to say where a trip's route must pass before the matcher is worth
 * running on it (ADR-0007).
 */
public record Circle(GeoPoint centre, double radiusMeters) {

    public Circle {
        Objects.requireNonNull(centre, "centre");
        Checks.finiteAtLeast(radiusMeters, 0, "radius");
    }

    public boolean contains(GeoPoint p) {
        return Distance.meters(centre, p) <= radiusMeters;
    }
}
