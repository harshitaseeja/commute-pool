package io.github.harshitaseeja.commutepool.geo;

/**
 * A latitude/longitude rectangle that contains every point within some distance of a centre.
 *
 * <p>Comparing four numbers is far cheaper than a haversine, so search rejects most route points
 * with this before measuring the real distance. The box is never too small, only a little too
 * big at the corners. Not meant for circles that cross the antimeridian (longitude ±180).
 *
 * @see <a href="http://janmatuschek.de/LatitudeLongitudeBoundingCoordinates">Bounding coordinates (J. Matuschek)</a>
 */
public record BoundingBox(double minLat, double maxLat, double minLon, double maxLon) {

    /** The smallest box containing the circle of {@code meters} around {@code center}. */
    public static BoundingBox around(GeoPoint center, double meters) {
        double angle = meters / Distance.EARTH_RADIUS_METERS; // radians of arc
        double latSpan = Math.toDegrees(angle);
        double ratio = Math.sin(angle) / Math.cos(Math.toRadians(center.lat()));
        double lonSpan = ratio >= 1 ? 180 : Math.toDegrees(Math.asin(ratio));
        return new BoundingBox(Math.max(-90, center.lat() - latSpan), Math.min(90, center.lat() + latSpan),
                Math.max(-180, center.lon() - lonSpan), Math.min(180, center.lon() + lonSpan));
    }

    public boolean contains(GeoPoint p) {
        return p.lat() >= minLat && p.lat() <= maxLat && p.lon() >= minLon && p.lon() <= maxLon;
    }
}
