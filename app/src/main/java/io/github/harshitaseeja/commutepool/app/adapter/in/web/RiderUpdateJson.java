package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.NavigationHint;
import io.github.harshitaseeja.commutepool.live.RiderUpdate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;

/**
 * One server-sent event to a rider: a {@link RiderUpdate} as flat JSON, with a {@code state} the
 * page switches on. Fields that don't apply to a state are null.
 */
record RiderUpdateJson(String state, Instant departure, Boolean late, Integer aboutMinutes, Boolean boarded,
                       Double lat, Double lon, Instant at, Instant pickupEta, Instant dropEta, String mapsUrl,
                       String endedReason) {

    static RiderUpdateJson of(RiderUpdate update) {
        return switch (update) {
            case RiderUpdate.NotStarted n -> new RiderUpdateJson("NOT_STARTED", n.departure(), n.late(), null, null,
                    null, null, null, null, null, null, null);
            case RiderUpdate.Hidden h -> new RiderUpdateJson("ON_THE_WAY", null, null, h.aboutMinutes(), h.boarded(),
                    null, null, null, null, null, null, null);
            case RiderUpdate.Visible v -> new RiderUpdateJson("LIVE", null, null, null, v.boarded(),
                    v.position().lat(), v.position().lon(), v.at(), v.pickupEta(), v.dropEta(), mapsUrl(v.navigation()), null);
            case RiderUpdate.Ended e -> new RiderUpdateJson("ENDED", null, null, null, null, null, null, null, null, null,
                    null, e.reason().name());
        };
    }

    /** Whether the stream should close after this update: nothing more will be shared. */
    boolean last() {
        return "ENDED".equals(state);
    }

    /**
     * A Google Maps directions URL (the documented, key-free "Maps URLs" format) from the car to
     * the pickup, through the waypoint that keeps it on the driver's road (framing §8.3).
     */
    static String mapsUrl(NavigationHint hint) {
        if (hint == null) {
            return null;
        }
        StringBuilder url = new StringBuilder("https://www.google.com/maps/dir/?api=1&travelmode=driving")
                .append("&origin=").append(coordinates(hint.origin()))
                .append("&destination=").append(coordinates(hint.destination()));
        hint.optionalWaypoint().ifPresent(w -> url.append("&waypoints=").append(coordinates(w)));
        return url.toString();
    }

    private static String coordinates(GeoPoint p) {
        return URLEncoder.encode(String.format(Locale.ROOT, "%.6f,%.6f", p.lat(), p.lon()), StandardCharsets.UTF_8);
    }
}
