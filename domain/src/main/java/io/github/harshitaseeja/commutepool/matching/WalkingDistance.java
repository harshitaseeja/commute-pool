package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Optional;

/**
 * Port: the walk between two points.
 *
 * <p>Adapters outside the domain implement it: live foot routing on the VM, or the precomputed H3
 * table on the fallback host (framing §11).
 *
 * <p>Contract: the walk is never shorter than the straight-line distance. Matching relies on this
 * to stop looking early; an adapter that breaks it can only cost a slightly worse pickup, never a
 * wrong one.
 */
@FunctionalInterface
public interface WalkingDistance {

    /** The walk from {@code from} to {@code to}, or empty if there is no walking path. */
    Optional<Walk> walk(GeoPoint from, GeoPoint to);
}
