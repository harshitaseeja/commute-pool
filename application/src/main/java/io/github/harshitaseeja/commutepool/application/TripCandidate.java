package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.util.Objects;

/**
 * A trip that {@link TripFilter} let through, described by what the store knows without loading
 * its route (ADR-0008). The distances may be underestimated and the length overestimated, never
 * the reverse: search uses them to bound the trip's best score
 * ({@code SearchBounds.bestScore}).
 *
 * @param startToRouteAtLeast        straight line from the rider's start to the nearest route point, or less
 * @param destinationToRouteAtLeast  straight line from the destination to the nearest route point, or less
 * @param routeMetersAtMost          length along the route, or more
 */
public record TripCandidate(TripId tripId, double startToRouteAtLeast, double destinationToRouteAtLeast,
                            double routeMetersAtMost) {

    /** @throws IllegalArgumentException for a negative or non-finite value: an adapter bug, made loud */
    public TripCandidate {
        Objects.requireNonNull(tripId, "tripId");
        Checks.finiteAtLeast(startToRouteAtLeast, 0, "start to route");
        Checks.finiteAtLeast(destinationToRouteAtLeast, 0, "destination to route");
        Checks.finiteAtLeast(routeMetersAtMost, 0, "route length");
    }
}
