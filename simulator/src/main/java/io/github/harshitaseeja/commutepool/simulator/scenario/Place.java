package io.github.harshitaseeja.commutepool.simulator.scenario;

/**
 * A home area or a work hub: trips start or end at random points within {@code radiusMeters} of
 * its centre. {@code weight} is its share of trips relative to the other places in its list.
 * Coordinates are hand-picked and approximate (framing §10).
 */
public record Place(String name, double lat, double lon, double radiusMeters, double weight) {

    public Place {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("a place needs a name");
        }
        if (!(radiusMeters > 0) || !(weight > 0)) {
            throw new IllegalArgumentException(name + ": radius and weight must be positive");
        }
    }
}
