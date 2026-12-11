package io.github.harshitaseeja.commutepool.testing;

import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.TripId;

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
}
