package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.common.Checks;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Objects;

/**
 * One vertex of a routing engine's polyline: where it is, the free-flow driving time to it from
 * the start of the route, and whether a car may stop on the road from here to the next vertex.
 *
 * <p>{@code stopAllowed} comes from the routing engine's road tags (bridge, tunnel, motorway:
 * ADR-0012). The driver's app sends it with the route it chose; only the route knows whether a
 * point is on the flyover or on the road underneath it.
 */
public record Vertex(GeoPoint point, double freeFlowSeconds, boolean stopAllowed) {

    public Vertex {
        Objects.requireNonNull(point, "point");
        Checks.finiteAtLeast(freeFlowSeconds, 0, "free-flow seconds");
    }

    /** A vertex on a road where a car may stop: what a route without road tags assumes. */
    public Vertex(GeoPoint point, double freeFlowSeconds) {
        this(point, freeFlowSeconds, true);
    }
}
