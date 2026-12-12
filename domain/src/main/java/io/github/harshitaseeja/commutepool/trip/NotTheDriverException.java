package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.driver.DriverId;

/** Someone other than the trip's driver tried a driver-only action. */
public class NotTheDriverException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public NotTheDriverException(TripId trip, DriverId who) {
        super("driver " + who.value() + " does not drive trip " + trip.value());
    }
}
