package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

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
}
