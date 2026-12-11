package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * What a rider searches for: from where, to where, leaving home when, with which settings.
 */
public record RideQuery(GeoPoint start, GeoPoint destination, Instant leaveTime, SearchSettings settings) {

    public RideQuery {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(leaveTime, "leaveTime");
        Objects.requireNonNull(settings, "settings");
    }

    /**
     * Is a driver due at the pickup at {@code eta} acceptable, given the rider needs {@code walk}
     * to get there and it is {@code now}?
     *
     * <p>The window is measured from when the rider would reach the pickup (framing §6.3). It
     * never opens before {@code now + walk}: a car that passes before the rider can possibly get
     * there is no offer, however early the rider said they'd accept.
     */
    public boolean acceptsPickupAt(Instant eta, Duration walk, Instant now) {
        Instant atPickup = leaveTime.plus(walk);
        Instant earliest = atPickup.minus(settings.earlierBy());
        Instant reachable = now.plus(walk);
        if (earliest.isBefore(reachable)) {
            earliest = reachable;
        }
        return !eta.isBefore(earliest) && !eta.isAfter(atPickup.plus(settings.laterBy()));
    }
}
