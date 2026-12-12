package io.github.harshitaseeja.commutepool.simulator.routing;

/** A route vertex and the free-flow seconds to reach it from the start: what the API's PUT /trips takes. */
public record TimedPoint(double lat, double lon, double seconds) {
}
