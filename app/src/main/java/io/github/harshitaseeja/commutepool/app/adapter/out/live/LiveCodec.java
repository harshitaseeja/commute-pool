package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.UUID;

/**
 * Live events and fixes as short text for Redis: {@code |}-separated fields, the first naming the
 * kind. A few dozen bytes each, at ~3k a second; no JSON library or type metadata in the way.
 * Doubles print in full ({@link Double#toString}) so a value round-trips exactly.
 */
final class LiveCodec {

    private static final String SEP = "|";

    private LiveCodec() {
    }

    static String encode(PositionFix fix) {
        return String.join(SEP, Double.toString(fix.point().lat()), Double.toString(fix.point().lon()),
                Long.toString(fix.at().toEpochMilli()), Integer.toString(fix.progressIndex()), fix.hidden() ? "1" : "0");
    }

    static PositionFix decodeFix(String text) {
        String[] f = text.split("\\|", -1);
        return new PositionFix(new GeoPoint(Double.parseDouble(f[0]), Double.parseDouble(f[1])),
                Instant.ofEpochMilli(Long.parseLong(f[2])), Integer.parseInt(f[3]), "1".equals(f[4]));
    }

    static String encode(LiveEvent event) {
        return switch (event) {
            case LiveEvent.Started s -> String.join(SEP, "S", s.tripId().value().toString(),
                    Long.toString(s.startedAt().toEpochMilli()));
            case LiveEvent.Moved m -> String.join(SEP, "M", m.tripId().value().toString(),
                    Long.toString(m.at().toEpochMilli()), Integer.toString(m.progressIndex()),
                    m.shownPosition().map(p -> Double.toString(p.lat())).orElse(""),
                    m.shownPosition().map(p -> Double.toString(p.lon())).orElse(""));
            case LiveEvent.BookingChanged b -> String.join(SEP, "B", b.tripId().value().toString(),
                    b.bookingId().value().toString(), b.status().name());
        };
    }

    static LiveEvent decodeEvent(String text) {
        String[] f = text.split("\\|", -1);
        TripId trip = new TripId(UUID.fromString(f[1]));
        return switch (f[0]) {
            case "S" -> new LiveEvent.Started(trip, Instant.ofEpochMilli(Long.parseLong(f[2])));
            case "M" -> new LiveEvent.Moved(trip, Instant.ofEpochMilli(Long.parseLong(f[2])), Integer.parseInt(f[3]),
                    f[4].isEmpty() ? null : new GeoPoint(Double.parseDouble(f[4]), Double.parseDouble(f[5])));
            case "B" -> new LiveEvent.BookingChanged(trip, new BookingId(UUID.fromString(f[2])), BookingStatus.valueOf(f[3]));
            default -> throw new IllegalArgumentException("unknown live event: " + text);
        };
    }
}
