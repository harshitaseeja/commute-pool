package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.time.Instant;

/** What a rider watching their booked trip is shown at one moment (framing §8.3, §8.4). */
public sealed interface RiderUpdate {

    /** The driver hasn't pressed Start. {@code late}: it's more than 5 minutes past the departure. */
    record NotStarted(Instant departure, boolean late) implements RiderUpdate {
    }

    /**
     * The car is inside a privacy zone, or hasn't sent a position yet: only a coarse countdown to
     * the rider's next stop (pickup, or drop once boarded), in steps of 5 minutes.
     */
    record Hidden(int aboutMinutes, boolean boarded) implements RiderUpdate {
    }

    /**
     * Where the car is. {@code pickupEta} and {@code navigation} are null once the car is past the
     * pickup or the rider has boarded.
     */
    record Visible(GeoPoint position, Instant at, Instant pickupEta, Instant dropEta, boolean boarded,
                   NavigationHint navigation) implements RiderUpdate {
    }

    /**
     * Sharing stops: the rider was dropped, marked a no-show, the car went on without them, or
     * the trip is long over.
     */
    record Ended(Reason reason) implements RiderUpdate {
        public enum Reason { DROPPED, NO_SHOW, PICKUP_MISSED, TRIP_OVER }
    }
}
