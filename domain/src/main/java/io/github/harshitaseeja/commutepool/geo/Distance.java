package io.github.harshitaseeja.commutepool.geo;

/**
 * Straight-line ("as the crow flies") distance on the Earth's surface.
 *
 * <p>Used as the cheap first filter in matching and, in v1, as the distance from the drop
 * point to the rider's destination (framing §6.2). It never overestimates a road or walking
 * distance, which is what makes it safe as a filter.
 */
public final class Distance {

    /** Mean Earth radius in metres (IUGG). */
    public static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private Distance() {
        // Utility class: only static methods, never instantiated.
    }

    /**
     * Below this, {@link #asin} uses its series: points up to ~127 km apart, i.e. every distance
     * inside a city.
     */
    static final double SERIES_LIMIT = 0.01;

    /** Great-circle distance between two points, in metres (haversine formula). */
    public static double meters(GeoPoint a, GeoPoint b) {
        double lat1 = Math.toRadians(a.lat());
        double lat2 = Math.toRadians(b.lat());
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(b.lon() - a.lon());
        double sinLat = Math.sin(dLat / 2);
        double sinLon = Math.sin(dLon / 2);
        double h = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLon * sinLon;
        return 2 * EARTH_RADIUS_METERS * asin(Math.min(1, Math.sqrt(h)));
    }

    /**
     * {@code asin(x)}, fast for the small x of city distances. Java's {@code Math.asin} has no
     * hardware shortcut and was the search's single biggest CPU cost (experiment 005 §5). For
     * x < 0.01 the series x + x³/6 + 3x⁵/40 + 5x⁷/112 is exact to double precision: the next
     * term, 35x⁹/1152, is below 1e-17 of x.
     */
    static double asin(double x) {
        if (x >= SERIES_LIMIT) {
            return Math.asin(x);
        }
        double x2 = x * x;
        return x * (1 + x2 * (1.0 / 6 + x2 * (3.0 / 40 + x2 * (5.0 / 112))));
    }

    /**
     * The point {@code meters} away from {@code from} heading {@code bearingRadians} (0 = north,
     * π/2 = east), on a flat local approximation: within a metre for the few hundred metres it is
     * used over (privacy zones).
     */
    public static GeoPoint moved(GeoPoint from, double bearingRadians, double meters) {
        double north = meters * Math.cos(bearingRadians);
        double east = meters * Math.sin(bearingRadians);
        double dLat = Math.toDegrees(north / EARTH_RADIUS_METERS);
        double dLon = Math.toDegrees(east / (EARTH_RADIUS_METERS * Math.cos(Math.toRadians(from.lat()))));
        return new GeoPoint(from.lat() + dLat, from.lon() + dLon);
    }
}
