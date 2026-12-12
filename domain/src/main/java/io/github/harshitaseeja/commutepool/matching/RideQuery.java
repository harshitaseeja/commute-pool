package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * What a rider searches for: from where, to where, leaving home when, with which settings.
 */
public record RideQuery(GeoPoint start, GeoPoint destination, Instant leaveTime, SearchSettings settings) {

    /**
     * The slowest pace, in metres per second, at which a walk to a pickup still counts. Walks are
     * already capped at the pickup radius in distance; a walking adapter may still report a slow
     * one (waits at junctions, flyover stairs), and those are not offered. It bounds
     * {@link #longestWalk()}, which lets search ask the store for a closed time window whatever
     * the walking adapter (ADR-0007).
     */
    public static final double SLOWEST_WALK_METERS_PER_SECOND = 0.8;

    public RideQuery {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(leaveTime, "leaveTime");
        Objects.requireNonNull(settings, "settings");
    }

    /**
     * Where every pickup the matcher offers lies: within the pickup radius by straight line,
     * since no walk is shorter than that ({@link WalkingDistance}).
     */
    public Circle pickupArea() {
        return new Circle(start, settings.pickupRadiusMeters());
    }

    /** The longest walk to a pickup worth offering: the pickup radius at the slowest pace (~21 min for 1 km). */
    public Duration longestWalk() {
        return Duration.ofMillis(Math.round(settings.pickupRadiusMeters() / SLOWEST_WALK_METERS_PER_SECOND * 1000));
    }

    /**
     * When a driver may be at a pickup for {@link #acceptsPickupAt} to accept them, at {@code now}:
     * never before the earliest the rider would take, nor before now; never after the latest they
     * would take after the {@linkplain #longestWalk() longest walk}. A necessary condition, like
     * {@link #pickupArea()}: search can skip trips that are never on the road in it.
     */
    public PickupWindow pickupWindow(Instant now) {
        Instant windowOpens = leaveTime.minus(settings.earlierBy());
        return new PickupWindow(windowOpens.isAfter(now) ? windowOpens : now,
                leaveTime.plus(longestWalk()).plus(settings.laterBy()));
    }

    /**
     * Is a driver due at the pickup at {@code eta} acceptable, given the rider needs {@code walk}
     * to get there and it is {@code now}?
     *
     * <p>The window is measured from when the rider would reach the pickup (framing §6.3). It
     * never opens before {@code now + walk}: a car that passes before the rider can possibly get
     * there is no offer, however early the rider said they'd accept. A walk longer than
     * {@link #longestWalk()} is never accepted.
     */
    public boolean acceptsPickupAt(Instant eta, Duration walk, Instant now) {
        if (walk.compareTo(longestWalk()) > 0) {
            return false;
        }
        Instant atPickup = leaveTime.plus(walk);
        Instant earliest = atPickup.minus(settings.earlierBy());
        Instant reachable = now.plus(walk);
        if (earliest.isBefore(reachable)) {
            earliest = reachable;
        }
        return !eta.isBefore(earliest) && !eta.isAfter(atPickup.plus(settings.laterBy()));
    }
}
