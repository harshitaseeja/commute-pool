package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;

/** Port: messages to people who aren't looking at the app (push, SMS…). */
public interface Notifications {

    /** "Your trip was due to leave at …: press Start when you set off" (framing §8.4). */
    void remindToStart(DriverId driver, TripId trip, Instant departure);
}
