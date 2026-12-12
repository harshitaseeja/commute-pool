package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.time.Instant;
import java.util.Objects;

/**
 * The car's latest known position, and how far along the route that is. Only the latest is kept,
 * per trip: there is no location history (framing §8.3).
 *
 * @param hidden true if the point is inside one of the driver's privacy zones: it never leaves
 *               the server
 */
public record PositionFix(GeoPoint point, Instant at, int progressIndex, boolean hidden) implements CarProgress {

    public PositionFix {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(at, "at");
        if (progressIndex < 0) {
            throw new IllegalArgumentException("progress index must be >= 0: " + progressIndex);
        }
    }
}
