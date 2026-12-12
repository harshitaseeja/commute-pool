package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.geo.Circle;

import java.util.Objects;

/**
 * What search may use to avoid loading trips, for one query ({@link TripMatcher#searchBounds}):
 * every offer has its pickup in {@code pickupArea} and its drop in {@code dropArea} (ADR-0007), and
 * no offer scores more than {@link #bestScore} allows for how close its route comes (ADR-0008).
 * Necessary conditions only: a trip that meets them may still get no offer.
 *
 * @param startToDestinationMeters  the rider's distance to the destination, as the matcher measures it
 */
public record SearchBounds(Circle pickupArea, Circle dropArea, double startToDestinationMeters) {

    /**
     * Floating-point slack: {@link #bestScore} is rounded up by this relative amount, so rounding
     * can never leave it a hair below a score it is meant to bound.
     */
    static final double ROUND_UP = 1e-9;

    public SearchBounds {
        Objects.requireNonNull(pickupArea, "pickupArea");
        Objects.requireNonNull(dropArea, "dropArea");
        Checks.finiteAtLeast(startToDestinationMeters, 0, "start to destination");
    }

    /**
     * The highest {@link Offer#rankScore()} any offer from a trip can have, given lower bounds on
     * how close its route comes to the rider's start and destination (straight line) and an upper
     * bound on its length.
     *
     * <p>Why it holds: rankScore is {@code match × ride / (walk + ride)}. The walk is never shorter
     * than the straight line to the pickup, a route point, so never shorter than
     * {@code startToRouteAtLeast}. The drop is a route point too, so its distance to the
     * destination is at least {@code destinationToRouteAtLeast}, which caps the match at
     * {@code 1 − that / d(S,D)} ({@link Progress}). The ride is part of the route. A larger match,
     * a shorter walk and a longer ride all raise the score, so the bounds give its maximum.
     */
    public double bestScore(double startToRouteAtLeast, double destinationToRouteAtLeast, double routeMetersAtMost) {
        if (!(startToDestinationMeters > 0) || !(routeMetersAtMost > 0)) {
            return 0; // no ride, or nowhere to go: the matcher makes no offer
        }
        double match = Math.clamp(1 - Math.max(0, destinationToRouteAtLeast) / startToDestinationMeters, 0.0, 1.0);
        double rideShare = routeMetersAtMost / (Math.max(0, startToRouteAtLeast) + routeMetersAtMost);
        return match * rideShare * (1 + ROUND_UP);
    }
}
