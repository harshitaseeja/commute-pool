package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * A circle around a place a driver's trips start or end (usually home), inside which riders never
 * see the car (framing §8.3, ADR-0011).
 *
 * <p>The centre is <em>not</em> the place: it is drawn at a random offset, with a random radius,
 * so the circle's middle gives nothing away. Drawn once per driver and place and kept: a fresh
 * circle per trip would let anyone who sees many of them average their centres back to the home.
 */
public record PrivacyZone(GeoPoint centre, double radiusMeters) {

    public static final double MIN_RADIUS_METERS = 400;
    public static final double MAX_RADIUS_METERS = 700;
    /** The protected place is always at least this far inside the edge. */
    public static final double MIN_INSET_METERS = 150;

    public PrivacyZone {
        Objects.requireNonNull(centre, "centre");
        Checks.finiteAtLeast(radiusMeters, MIN_RADIUS_METERS, "radius");
        if (radiusMeters > MAX_RADIUS_METERS) {
            throw new IllegalArgumentException("radius above " + MAX_RADIUS_METERS + ": " + radiusMeters);
        }
    }

    /**
     * A new zone hiding {@code place}: radius uniform in [400, 700] m, and the place uniformly
     * anywhere in the disc at least {@link #MIN_INSET_METERS} inside the edge (uniform by area, so
     * the centre isn't biased towards the place).
     */
    public static PrivacyZone around(GeoPoint place, RandomGenerator random) {
        double radius = MIN_RADIUS_METERS + random.nextDouble() * (MAX_RADIUS_METERS - MIN_RADIUS_METERS);
        double offset = (radius - MIN_INSET_METERS) * Math.sqrt(random.nextDouble());
        double bearing = random.nextDouble() * 2 * Math.PI;
        return new PrivacyZone(Distance.moved(place, bearing, offset), radius);
    }

    /** True if a position here must not be shown. */
    public boolean covers(GeoPoint point) {
        return Distance.meters(centre, point) <= radiusMeters;
    }

    /** True if this zone already hides {@code place} well enough to reuse for it. */
    public boolean shields(GeoPoint place) {
        return Distance.meters(centre, place) <= radiusMeters - MIN_INSET_METERS;
    }
}
