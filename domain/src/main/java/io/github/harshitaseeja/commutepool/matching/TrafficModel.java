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

    /** The multiplier for free-flow times of a trip leaving at {@code departure}; at least 1. */
    double factorFor(Instant departure);
}
