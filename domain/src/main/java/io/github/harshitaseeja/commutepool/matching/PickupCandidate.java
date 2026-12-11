package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.trip.RoutePoint;

import java.util.Objects;

/**
 * A route point close enough, by straight line, to be worth asking the walking adapter about.
 *
 * @param straightLineMeters  a lower bound on the walk to it
 */
public record PickupCandidate(RoutePoint point, double straightLineMeters) {

    public PickupCandidate {
        Objects.requireNonNull(point, "point");
    }
}
