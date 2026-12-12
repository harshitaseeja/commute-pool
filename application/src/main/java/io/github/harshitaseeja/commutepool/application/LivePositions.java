package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.util.Optional;

/**
 * Port: the latest position of each live trip, and nothing older: no location history
 * (framing §8.3). Entries expire on their own a while after the last report, so a trip that
 * simply stops reporting leaves nothing behind.
 */
public interface LivePositions {

    Optional<PositionFix> latest(TripId trip);

    void put(TripId trip, PositionFix fix);
}
