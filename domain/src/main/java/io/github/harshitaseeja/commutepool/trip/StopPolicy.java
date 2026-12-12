package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.List;

/**
 * Port: can a car stop at this point?
 *
 * <p>Asked once per route point when a route is built, and stored on the point, so search never
 * asks again. v1 allows every point (framing §6.4). Later an adapter can say no on flyovers, in
 * tunnels and on expressways using OpenStreetMap tags, without touching matching.
 */
@FunctionalInterface
public interface StopPolicy {

    StopPolicy ANYWHERE = point -> true;

    boolean canStopAt(GeoPoint point);

    /** Stops only where both this policy and {@code other} allow it. */
    default StopPolicy and(StopPolicy other) {
        return point -> canStopAt(point) && other.canStopAt(point);
    }

    /**
     * No stop within {@code meters} (straight line) of any of {@code places}: used to keep pickups
     * and drops off a driver's doorstep, so search results never show where they live (ADR-0011).
     */
    static StopPolicy awayFrom(List<GeoPoint> places, double meters) {
        List<GeoPoint> copy = List.copyOf(places);
        return point -> copy.stream().allMatch(p -> Distance.meters(p, point) > meters);
    }
}
