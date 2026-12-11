package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.TripId;

import java.io.Serial;

/**
 * The trip stayed locked by other bookings for longer than we are willing to wait. Rare (a
 * handful of riders per trip), and safe to retry; the API turns it into "503, retry after 1 s".
 */
public final class TripBusyException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TripBusyException(TripId id, Throwable cause) {
        super("trip " + id.value() + " is busy; retry", cause);
    }
}
