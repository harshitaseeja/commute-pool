package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.rider.RiderId;

/** The rider already holds as many bookings as the service allows (the demo's per-visitor cap). */
public class BookingLimitReachedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public BookingLimitReachedException(RiderId rider, int limit) {
        super("rider " + rider.value() + " already holds " + limit + " bookings");
    }
}
