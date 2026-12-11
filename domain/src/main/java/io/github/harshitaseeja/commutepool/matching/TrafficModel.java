package io.github.harshitaseeja.commutepool.matching;

import java.time.Instant;

/**
 * Port: how much slower than empty roads a trip will be.
 *
 * <p>Routing engines assume empty roads, so their times are always too optimistic in Bengaluru
 * traffic (framing §8.1). The ETA at a point is {@code departure + freeFlowSeconds × factor}.
 */
@FunctionalInterface
public interface TrafficModel {

    TrafficModel EMPTY_ROADS = departure -> 1.0;

    /**
     * No model may say traffic more than this many times slower than empty roads. Search relies on
     * the bound to know how long ago a trip could have departed and still reach the rider. Bengaluru's
     * worst published figures are well under it (TomTom, framing §8.2).
     */
    double MAX_FACTOR = 2.5;

    /** The multiplier for free-flow times of a trip leaving at {@code departure}; 1 to {@link #MAX_FACTOR}. */
    double factorFor(Instant departure);
}
