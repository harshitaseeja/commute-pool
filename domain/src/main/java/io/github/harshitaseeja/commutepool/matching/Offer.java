package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * One ride offer for a rider: everything the result card shows (framing §5), all about the
 * rider's own trip and nothing about where the driver is going.
 *
 * @param walk             from the rider's start to the pickup
 * @param pickupEta        when the driver is expected at the pickup
 * @param dropEta          when the driver is expected at the drop
 * @param matchFraction    how close the car gets the rider, 0..1 (shown as match %)
 * @param carShare         share of the rider's progress done by the car, 0..1
 * @param remainingMeters  distance from the drop to the destination (shown as km left)
 * @param ridePath         the road the rider would be driven along, pickup to drop: what they will
 *                         see from the car anyway, and nothing before the pickup or after the drop
 *                         (ADR-0011). Read-only; usually a view of the route, so not copied.
 */
public record Offer(TripId tripId, RoutePoint pickup, RoutePoint drop, Walk walk, Instant pickupEta,
                    Instant dropEta, double matchFraction, double carShare, double remainingMeters,
                    List<GeoPoint> ridePath)
        implements MatchResult {

    /**
     * Best offer first, by {@link #rankScore()}; equal scores (common: many drivers share a road)
     * by the earlier pickup, then by trip id. A total order, so the same trips always give the
     * same list, and the same offers make the top {@code n}, whatever order the store returned.
     */
    public static final Comparator<Offer> BEST_FIRST = Comparator.comparingDouble(Offer::rankScore).reversed()
            .thenComparing(Offer::pickupEta)
            .thenComparing(o -> o.tripId().value());

    public Offer {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(drop, "drop");
        Objects.requireNonNull(walk, "walk");
        Objects.requireNonNull(pickupEta, "pickupEta");
        Objects.requireNonNull(dropEta, "dropEta");
        if (drop.index() <= pickup.index()) {
            throw new IllegalArgumentException("drop must come after pickup: " + pickup.index() + " .. " + drop.index());
        }
        if (!(drop.offsetMeters() > pickup.offsetMeters())) {
            throw new IllegalArgumentException("the ride must have a length");
        }
        Checks.finiteAtLeast(matchFraction, 0, "match fraction");
        Checks.finiteAtLeast(carShare, 0, "car share");
        if (matchFraction > 1 || carShare > 1) {
            throw new IllegalArgumentException("fractions must be at most 1: " + matchFraction + ", " + carShare);
        }
        Checks.finiteAtLeast(remainingMeters, 0, "remaining meters");
        Objects.requireNonNull(ridePath, "ridePath");
        if (ridePath.size() < 2) {
            throw new IllegalArgumentException("a ride path needs at least the pickup and the drop");
        }
    }

    /** The stretch of the route this rider would hold seats on. */
    public SeatInterval seatInterval() {
        return new SeatInterval(pickup.index(), drop.index());
    }

    public double rideMeters() {
        return drop.offsetMeters() - pickup.offsetMeters();
    }

    /**
     * {@code match × ride / (walk + ride)}: how close the car gets you, discounted by how much of
     * your own movement is on foot (framing §6.2). A placeholder to tune with the match-rate metric.
     */
    public double rankScore() {
        double ride = rideMeters();
        return matchFraction * ride / (walk.meters() + ride);
    }
}
