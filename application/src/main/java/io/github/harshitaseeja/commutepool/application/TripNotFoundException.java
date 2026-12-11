package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.TripId;

import java.io.Serial;

/** No trip has this id. The API turns it into "404 Not Found". */
public final class TripNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TripNotFoundException(TripId id) {
        super("no trip " + id.value());
    }
}
