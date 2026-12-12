package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.Trip;

import java.time.Instant;
import java.util.Objects;

/**
 * When the driver is expected at each point of the route (framing §8.2): expected departure +
 * free-flow seconds × traffic factor. The expected departure is the published one until the
 * driver presses Start, and the start time after (framing §8.1).
 */
public record DriverSchedule(Instant departure, double trafficFactor) {

    public DriverSchedule {
        Objects.requireNonNull(departure, "departure");
        Checks.finiteAtLeast(trafficFactor, 1, "traffic factor");
        if (trafficFactor > TrafficModel.MAX_FACTOR) {
            throw new IllegalArgumentException("traffic factor above " + TrafficModel.MAX_FACTOR + ": " + trafficFactor);
        }
    }

    /** The schedule for {@code trip}; refuses a nonsense factor from the traffic port. */
    public static DriverSchedule of(Trip trip, TrafficModel traffic) {
        double factor = traffic.factorFor(trip.expectedDeparture());
        if (!(factor >= 1 && factor <= TrafficModel.MAX_FACTOR)) {
            throw new IllegalStateException("TrafficModel returned " + factor);
        }
        return new DriverSchedule(trip.expectedDeparture(), factor);
    }

    /**
     * The schedule riders were shown when they booked: from the published departure, whatever
     * the start. What a driver who starts early still owes the rider (framing §8.4).
     */
    public static DriverSchedule published(Trip trip, TrafficModel traffic) {
        double factor = traffic.factorFor(trip.departure());
        if (!(factor >= 1 && factor <= TrafficModel.MAX_FACTOR)) {
            throw new IllegalStateException("TrafficModel returned " + factor);
        }
        return new DriverSchedule(trip.departure(), factor);
    }

    public Instant etaAt(RoutePoint point) {
        return departure.plusMillis(Math.round(point.freeFlowSeconds() * trafficFactor * 1000));
    }
}
