package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * The stop numbers the API shows instead of route point indices. Points are 50 m apart and
 * counted from the driver's start, so a raw index is the distance along the road from the
 * driver's doorstep, which undoes the doorstep buffer (review of M2, ADR-0011). Each trip's
 * numbers are its indices plus a secret per-trip offset: order and gaps survive (a pickup still
 * comes before its drop), the start doesn't.
 *
 * <p>The offset is an HMAC of the trip id, so nothing is stored and every server agrees. The
 * driver who publishes a trip is told its offset; nobody else is.
 */
@Component
final class StopNumbers {

    /** Offsets are below this, so a stop number always fits an int. */
    static final int MAX_OFFSET = 1_000_000;

    private final SecretKeySpec key;

    StopNumbers(@Value("${commute-pool.stop-number-secret}") String secret) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    int toPublic(TripId trip, int index) {
        return offset(trip) + index;
    }

    /** @throws IllegalArgumentException for a number this trip never showed (below its offset) */
    int toIndex(TripId trip, int stopNumber) {
        int index = stopNumber - offset(trip);
        if (index < 0) {
            throw new IllegalArgumentException("unknown stop " + stopNumber + " on trip " + trip.value());
        }
        return index;
    }

    int offset(TripId trip) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256"); // not thread-safe, and cheap to make
            mac.init(key);
            byte[] digest = mac.doFinal(trip.value().toString().getBytes(StandardCharsets.UTF_8));
            return (ByteBuffer.wrap(digest).getInt() & Integer.MAX_VALUE) % MAX_OFFSET;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
