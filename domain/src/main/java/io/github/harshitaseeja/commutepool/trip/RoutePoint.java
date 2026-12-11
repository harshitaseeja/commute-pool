package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Objects;

/**
 * One point on a driver's route.
 *
 * @param index            position in the route, 0 at the start; seat intervals are counted in these
 * @param point            where it is
 * @param offsetMeters     distance along the route from its start
 * @param freeFlowSeconds  driving time from the route's start on empty roads, before any traffic factor
 * @param stoppable        whether a car may stop here to pick up or drop a rider
 */
public record RoutePoint(int index, GeoPoint point, double offsetMeters, double freeFlowSeconds,
                         boolean stoppable) {

    public RoutePoint {
        Objects.requireNonNull(point, "point");
        if (index < 0) {
            throw new IllegalArgumentException("index must be >= 0: " + index);
        }
    }
}
