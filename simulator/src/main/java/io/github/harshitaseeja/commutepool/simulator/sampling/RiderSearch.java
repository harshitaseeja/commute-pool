package io.github.harshitaseeja.commutepool.simulator.sampling;

import java.time.LocalTime;

/** A rider's search: from home to their hub, leaving at a local time. */
public record RiderSearch(String home, String hub, Point from, Point to, LocalTime leave) {
}
