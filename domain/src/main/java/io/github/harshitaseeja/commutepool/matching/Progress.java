package io.github.harshitaseeja.commutepool.matching;

import java.util.Optional;

/**
 * How far from the destination the rider is at start, at the pickup and at the drop, and the
 * scores derived from that (framing §6.2).
 *
 * <p>All three checks in {@link #rejection} only get easier as the drop gets closer to the
 * destination. So checking a pickup against the best drop it could ever have is an upper bound:
 * if that fails, no real drop can pass, and the pickup isn't worth a walking call.
 */
record Progress(double startToDestination, double pickupToDestination, double dropToDestination) {

    /** The car moves the rider closer to where they are going. */
    boolean towardsDestination() {
        return dropToDestination < pickupToDestination;
    }

    /** How close the car gets the rider: (d(S,D) − d(Q,D)) / d(S,D), clamped to 0..1. */
    double matchFraction() {
        return Math.clamp((startToDestination - dropToDestination) / startToDestination, 0.0, 1.0);
    }

    /** Of all the progress the rider makes, the share the car does rather than the walk; 0..1. */
    double carShare() {
        double total = startToDestination - dropToDestination;
        if (total <= 0) {
            return 0;
        }
        return Math.clamp((pickupToDestination - dropToDestination) / total, 0.0, 1.0);
    }

    /** Why this progress isn't worth offering, or empty if it is. */
    Optional<Rejection> rejection(double minMatch) {
        if (!towardsDestination()) {
            return Optional.of(Rejection.NOT_TOWARDS_DESTINATION);
        }
        double match = matchFraction();
        if (match <= 0 || match < minMatch) {
            return Optional.of(Rejection.BELOW_MIN_MATCH);
        }
        if (carShare() < TripMatcher.MIN_CAR_SHARE) {
            return Optional.of(Rejection.CAR_SHARE_TOO_SMALL);
        }
        return Optional.empty();
    }
}
