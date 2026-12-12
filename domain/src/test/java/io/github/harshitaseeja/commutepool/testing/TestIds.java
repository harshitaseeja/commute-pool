package io.github.harshitaseeja.commutepool.testing;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;

import java.util.UUID;

/** Fresh ids for tests. Main code never makes ids itself; the caller passes them in. */
public final class TestIds {

    private TestIds() {
    }

    public static TripId tripId() {
        return new TripId(UUID.randomUUID());
    }

    public static BookingId bookingId() {
        return new BookingId(UUID.randomUUID());
    }

    public static RiderId riderId() {
        return new RiderId(UUID.randomUUID());
    }

    public static DriverId driverId() {
        return new DriverId(UUID.randomUUID());
    }

    /** The same PIN every time: tests that care about PINs make their own. */
    public static TripPin pin() {
        return new TripPin("1234");
    }
}
