package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.List;

/**
 * Google's encoded polyline format at 5 decimal places (about a metre): the compact text form of a
 * line that Google Directions, OSRM and Mapbox all send, a few characters per point. Each point is
 * the difference from the one before, so a road of short steps stays short on the wire.
 *
 * @see <a href="https://developers.google.com/maps/documentation/utilities/polylinealgorithm">the algorithm</a>
 */
final class Polyline {

    private static final double SCALE = 1e5;

    private Polyline() {
    }

    static String encode(List<GeoPoint> points) {
        StringBuilder out = new StringBuilder(points.size() * 6);
        long lastLat = 0;
        long lastLon = 0;
        for (GeoPoint p : points) {
            long lat = Math.round(p.lat() * SCALE);
            long lon = Math.round(p.lon() * SCALE);
            appendSigned(out, lat - lastLat);
            appendSigned(out, lon - lastLon);
            lastLat = lat;
            lastLon = lon;
        }
        return out.toString();
    }

    /** Zig-zag the sign into the low bit, then 5 bits per character, low bits first. */
    private static void appendSigned(StringBuilder out, long value) {
        long v = value < 0 ? ~(value << 1) : value << 1;
        while (v >= 0x20) {
            out.append((char) ((0x20 | (v & 0x1f)) + 63));
            v >>= 5;
        }
        out.append((char) (v + 63));
    }
}
