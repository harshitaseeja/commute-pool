package io.github.harshitaseeja.commutepool.geo;

import java.util.Objects;

/**
 * Where we operate. Trips and searches outside it are refused rather than half-served: the road
 * data (the OSM extract) and the search index's projection (UTM zone 43N, ADR-0007) both cover
 * only this area, and a point outside it could be silently missed by search.
 */
public record ServiceArea(String name, BoundingBox bounds) {

    /** The box the Bengaluru OSM extract was clipped to (routing/README.md). */
    public static final ServiceArea BENGALURU =
            new ServiceArea("Bengaluru", new BoundingBox(12.75, 13.25, 77.35, 77.90));

    public ServiceArea {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bounds, "bounds");
    }

    /** @throws IllegalArgumentException if {@code point} is outside, naming {@code what} it is */
    public void requireInside(GeoPoint point, String what) {
        if (!bounds.contains(point)) {
            throw new IllegalArgumentException(what + " " + point + " is outside the service area (" + name + ")");
        }
    }
}
