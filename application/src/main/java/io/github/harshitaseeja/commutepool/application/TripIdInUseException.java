package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.TripId;

import java.io.Serial;

/** The client chose a trip id that already belongs to a different trip. "409 Conflict". */
public final class TripIdInUseException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TripIdInUseException(TripId id) {
        super("trip id " + id.value() + " is already used for a different trip; choose a new one");
    }
}
