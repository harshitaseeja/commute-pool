package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.time.Duration;
import java.util.Optional;

/**
 * The crudest walking estimate: straight-line distance times a detour factor (streets are not
 * straight), at a fixed speed. For tests and the first M0 runs, before a foot-routing adapter exists.
 *
 * @param detourFactor     how much longer than the straight line a walk is, at least 1
 * @param metersPerSecond  walking speed
 */
public record StraightLineWalking(double detourFactor, double metersPerSecond) implements WalkingDistance {

    /** 1.3 m/s, about 4.7 km/h: a common planning value for adult walking speed. */
    public static final double DEFAULT_SPEED = 1.3;

    public StraightLineWalking {
        Checks.finiteAtLeast(detourFactor, 1, "detour factor");
        Checks.finitePositive(metersPerSecond, "walking speed");
    }

    public static StraightLineWalking withDetour(double detourFactor) {
        return new StraightLineWalking(detourFactor, DEFAULT_SPEED);
    }

    @Override
    public Optional<Walk> walk(GeoPoint from, GeoPoint to) {
        double meters = Distance.meters(from, to) * detourFactor;
        return Optional.of(new Walk(meters, Duration.ofMillis(Math.round(meters / metersPerSecond * 1000))));
    }
}
