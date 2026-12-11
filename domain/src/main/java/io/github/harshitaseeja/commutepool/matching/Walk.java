package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.common.Checks;

import java.time.Duration;
import java.util.Objects;

/**
 * A walk a rider would make: how far and how long. Both come from the walking adapter, which knows
 * slopes, crossings and footpaths better than a fixed walking speed would.
 */
public record Walk(double meters, Duration duration) {

    public Walk {
        Objects.requireNonNull(duration, "duration");
        Checks.finiteAtLeast(meters, 0, "walk meters");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("walk duration must not be negative: " + duration);
        }
    }
}
