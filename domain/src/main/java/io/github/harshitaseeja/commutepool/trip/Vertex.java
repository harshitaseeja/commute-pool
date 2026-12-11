package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.common.Checks;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Objects;

/**
 * One vertex of a routing engine's polyline: where it is, and the free-flow driving time to it
 * from the start of the route.
 */
public record Vertex(GeoPoint point, double freeFlowSeconds) {

    public Vertex {
        Objects.requireNonNull(point, "point");
        Checks.finiteAtLeast(freeFlowSeconds, 0, "free-flow seconds");
    }
}
