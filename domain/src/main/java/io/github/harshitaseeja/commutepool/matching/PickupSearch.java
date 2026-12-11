package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.trip.RoutePoint;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything a {@link PickupStrategy} needs to order the pickups of one trip for one rider.
 *
 * @param nearestFirst  stoppable points with free seats inside the radius by straight line, that
 *                      could lead to an offer; sorted by straight-line distance from the rider
 * @param now           when the search runs: the rider can't reach a pickup before now + walk
 */
public record PickupSearch(RideQuery query, List<PickupCandidate> nearestFirst, WalkingDistance walking,
                           DriverSchedule schedule, Instant now) {

    public PickupSearch {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(walking, "walking");
        Objects.requireNonNull(schedule, "schedule");
        Objects.requireNonNull(now, "now");
        nearestFirst = List.copyOf(nearestFirst);
    }

    /**
     * The pickup at {@code point}, if the rider can walk there within the radius and the driver is
     * due inside the time window and not before the rider can get there. Costs one walking call.
     */
    public Optional<Pickup> tryPickupAt(RoutePoint point) {
        return walking.walk(query.start(), point.point())
                .filter(walk -> walk.meters() <= query.settings().pickupRadiusMeters())
                .map(walk -> new Pickup(point, walk, schedule.etaAt(point)))
                .filter(pickup -> query.acceptsPickupAt(pickup.eta(), pickup.walk().duration(), now));
    }
}
