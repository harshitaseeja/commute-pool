package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;

import io.github.harshitaseeja.commutepool.trip.Trip;

import java.time.Duration;
import java.util.Objects;

/**
 * The knobs a rider can tweak after the first search (framing §5). The first search uses
 * {@link #defaults()}: generous values, so riders see offers first and tighten later.
 *
 * @param pickupRadiusMeters  furthest walk to a pickup point
 * @param earlierBy           how much earlier than "leave time + walk" a pickup may be
 * @param laterBy             how much later than "leave time + walk" a pickup may be
 * @param minMatch            lowest acceptable match, 0..1 (0.5 = the car gets you halfway)
 * @param seats               seats needed
 */
public record SearchSettings(double pickupRadiusMeters, Duration earlierBy, Duration laterBy,
                             double minMatch, int seats) {

    /** Nobody walks further than this to a carpool; also bounds what one search can scan. */
    public static final double MAX_RADIUS_METERS = 2_000;

    /** The furthest a pickup may be before or after "leave time + walk". */
    public static final Duration MAX_WINDOW = Duration.ofHours(2);

    public SearchSettings {
        Objects.requireNonNull(earlierBy, "earlierBy");
        Objects.requireNonNull(laterBy, "laterBy");
        Checks.finitePositive(pickupRadiusMeters, "pickup radius");
        if (pickupRadiusMeters > MAX_RADIUS_METERS) {
            throw new IllegalArgumentException("pickup radius above " + MAX_RADIUS_METERS + " m: " + pickupRadiusMeters);
        }
        if (earlierBy.isNegative() || laterBy.isNegative()) {
            throw new IllegalArgumentException("time window must not be negative");
        }
        if (earlierBy.compareTo(MAX_WINDOW) > 0 || laterBy.compareTo(MAX_WINDOW) > 0) {
            throw new IllegalArgumentException("time window above " + MAX_WINDOW.toMinutes() + " minutes either way");
        }
        if (!(minMatch >= 0 && minMatch <= 1)) {
            throw new IllegalArgumentException("minMatch must be in 0..1: " + minMatch);
        }
        if (seats < 1 || seats > Trip.MAX_SEATS) {
            throw new IllegalArgumentException("seats must be 1.." + Trip.MAX_SEATS + ": " + seats);
        }
    }

    /** First-search defaults: 1 km walk, 15 min earlier to 30 min later, at least 50% match, 1 seat. */
    public static SearchSettings defaults() {
        return new SearchSettings(1_000, Duration.ofMinutes(15), Duration.ofMinutes(30), 0.5, 1);
    }

    public SearchSettings withRadius(double meters) {
        return new SearchSettings(meters, earlierBy, laterBy, minMatch, seats);
    }

    public SearchSettings withWindow(Duration earlier, Duration later) {
        return new SearchSettings(pickupRadiusMeters, earlier, later, minMatch, seats);
    }

    public SearchSettings withMinMatch(double fraction) {
        return new SearchSettings(pickupRadiusMeters, earlierBy, laterBy, fraction, seats);
    }

    public SearchSettings withSeats(int count) {
        return new SearchSettings(pickupRadiusMeters, earlierBy, laterBy, minMatch, count);
    }
}
