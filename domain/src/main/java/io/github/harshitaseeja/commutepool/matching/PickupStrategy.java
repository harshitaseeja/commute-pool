package io.github.harshitaseeja.commutepool.matching;

import java.util.Iterator;

/**
 * Strategy: in which order to try the pickups of a route that work for a rider.
 *
 * <p>The matcher takes the first pickup that leads to an offer, so a pickup is only chosen if a
 * valid drop follows it (framing §6.1). Iterators are lazy: a good strategy asks the walking
 * adapter only as often as it needs to produce the next pickup.
 *
 * <p>A separate interface because the right order is still open (framing §13, open problem 1): a
 * route can pass the rider twice, and a longer walk can trade against a shorter wait. Swapping
 * the rule means a new implementation, not a change to {@link TripMatcher}.
 */
@FunctionalInterface
public interface PickupStrategy {

    /** Working pickups, most preferred first. */
    Iterator<Pickup> inPreferenceOrder(PickupSearch search);
}
