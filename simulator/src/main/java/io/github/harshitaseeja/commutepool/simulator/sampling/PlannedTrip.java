package io.github.harshitaseeja.commutepool.simulator.sampling;

import java.time.LocalTime;
import java.util.UUID;

/**
 * A driver's trip before routing: who, where from and to, when (local time), how many seats. A
 * driver's morning and evening trips share {@code driverId}, so they share privacy zones.
 */
public record PlannedTrip(UUID id, String home, String hub, Direction direction, LocalTime departure, int seats,
                          Point from, Point to, UUID driverId) {
}
