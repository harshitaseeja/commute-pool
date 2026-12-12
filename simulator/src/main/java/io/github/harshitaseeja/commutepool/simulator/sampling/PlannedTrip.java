package io.github.harshitaseeja.commutepool.simulator.sampling;

import java.time.LocalTime;
import java.util.UUID;

/** A driver's trip before routing: who, where from and to, when (local time), how many seats. */
public record PlannedTrip(UUID id, String home, String hub, Direction direction, LocalTime departure, int seats,
                          Point from, Point to) {
}
