package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.List;

/** Port: trips past their departure that haven't started, for the start reminder (framing §8.4). */
public interface LateStarts {

    /** A trip due a reminder. */
    record LateStart(TripId trip, DriverId driver, Instant departure) {
    }

    /**
     * Trips that departed in {@code [from, to]}, haven't started, and haven't been reminded;
     * at most {@code limit}, earliest first.
     */
    List<LateStart> dueForReminder(Instant from, Instant to, int limit);

    /** @return true if this call marked it; false if another server got there first */
    boolean markReminded(TripId trip);
}
