package io.github.harshitaseeja.commutepool.simulator.routing;

/**
 * A route vertex, the free-flow seconds to reach it from the start, and whether a car may stop
 * on the road from it to the next vertex: what the API's PUT /trips takes.
 */
public record TimedPoint(double lat, double lon, double seconds, boolean stopAllowed) {

    public TimedPoint(double lat, double lon, double seconds) {
        this(lat, lon, seconds, true);
    }

    TimedPoint withStopAllowed(boolean allowed) {
        return new TimedPoint(lat, lon, seconds, allowed);
    }
}
