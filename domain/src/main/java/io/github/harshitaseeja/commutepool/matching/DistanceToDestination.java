package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.List;

/**
 * Port: how far each of some points still is from the rider's destination, the
 * {@code d(·, destination)} of the match % (framing §6.2).
 *
 * <p>One-to-many on purpose: matching asks about every point of a route at once, and a road
 * distance adapter (open problem 8) answers that as one routing call, not hundreds. v1 uses the
 * straight line.
 *
 * <p>Contract: a distance is never shorter than the straight line ({@link Distance#meters}).
 * Search relies on it ({@link TripMatcher#searchBounds}), so the matcher enforces it where it
 * matters: an offer's drop counts as at least the straight line from the destination.
 */
@FunctionalInterface
public interface DistanceToDestination {

    DistanceToDestination STRAIGHT_LINE = (points, destination) ->
            points.stream().mapToDouble(p -> Distance.meters(p, destination)).toArray();

    /** Metres from each of {@code points} to {@code destination}, in the same order; finite and >= 0. */
    double[] meters(List<GeoPoint> points, GeoPoint destination);
}
