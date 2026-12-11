package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import java.io.Serial;
import java.util.UUID;

/**
 * A stored trip can't be rebuilt: its rows break a domain rule (say, more bookings than seats).
 * A server-side fault, never the caller's, so it must not look like a bad request.
 */
public final class CorruptTripException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    CorruptTripException(UUID tripId, RuntimeException cause) {
        super("stored trip " + tripId + " is corrupt: " + cause.getMessage(), cause);
    }
}
