package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.TripId;

import java.io.Serial;

/** The driver is already past the rider's pickup point, so the seat can't be booked. "409 Conflict". */
public final class PickupPassedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PickupPassedException(TripId id, int pickupIndex) {
        super("trip " + id.value() + " has already passed route point " + pickupIndex + "; search again");
    }
}
