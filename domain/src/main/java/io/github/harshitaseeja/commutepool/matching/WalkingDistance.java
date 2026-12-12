package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Optional;

/**
 * Port: the walk between two points.
 *
 * <p>Adapters outside the domain implement it: live foot routing on the VM, or the precomputed H3
 * table on the fallback host (framing §11).
 *
 * <p>Contract: the walk is never shorter than the straight-line distance. Search relies on it
 * (the pickup area, ADR-0007; the score bound, ADR-0008), so the matcher enforces it: a shorter
 * walk is counted as the straight line ({@link PickupSearch#tryPickupAt}). An approximate adapter
 * (a precomputed grid table, say) may undershoot without hiding an offer.
 */
@FunctionalInterface
public interface WalkingDistance {

    /** The walk from {@code from} to {@code to}, or empty if there is no walking path. */
    Optional<Walk> walk(GeoPoint from, GeoPoint to);
}
