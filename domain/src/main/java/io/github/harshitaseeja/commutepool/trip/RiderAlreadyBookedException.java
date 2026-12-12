package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.rider.RiderId;

import java.io.Serial;

/**
 * The rider already holds seats on this trip. One active booking per rider per trip: more seats
 * are asked for in that one booking, not by booking again (framing §7). "409 Conflict".
 */
public final class RiderAlreadyBookedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    RiderAlreadyBookedException(TripId tripId, RiderId riderId) {
        super("rider " + riderId.value() + " already has a booking on trip " + tripId.value()
                + "; ask for more seats in that booking instead");
    }
}
