package io.github.harshitaseeja.commutepool.geo;

/**
 * A point on the Earth in WGS84 degrees (the coordinates GPS and OpenStreetMap use).
 */
public record GeoPoint(double lat, double lon) {

    public GeoPoint {
        if (!(lat >= -90 && lat <= 90)) {
            throw new IllegalArgumentException("latitude out of range: " + lat);
        }
        if (!(lon >= -180 && lon <= 180)) {
            throw new IllegalArgumentException("longitude out of range: " + lon);
        }
    }

    /**
     * The point a fraction {@code t} (0..1) of the way from this point to {@code other}, by straight
     * interpolation of the coordinates. Accurate for the short segments of a road polyline; not
     * meant for points far apart or across the antimeridian.
     */
    public GeoPoint towards(GeoPoint other, double t) {
        if (!(t >= 0 && t <= 1)) {
            throw new IllegalArgumentException("t must be in 0..1: " + t);
        }
        return new GeoPoint(lat + (other.lat - lat) * t, lon + (other.lon - lon) * t);
    }
}
