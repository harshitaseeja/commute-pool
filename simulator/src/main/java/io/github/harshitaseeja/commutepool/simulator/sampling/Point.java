package io.github.harshitaseeja.commutepool.simulator.sampling;

/** A position in WGS84 degrees. The simulator's own type: it shares no code with the server. */
public record Point(double lat, double lon) {
}
