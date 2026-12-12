package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;

import java.util.Objects;
import java.util.Optional;

/**
 * The points for an "Open in Google Maps" link from the car to the rider's pickup (framing §8.3):
 * the rider gets a real traffic estimate for free, without an API key.
 *
 * <p>Google would pick its own fastest road, which may not be the driver's. One waypoint on the
 * driver's route, halfway (by distance) to the pickup, pins it to the same road for most trips.
 * The framing doc wanted the waypoint where the chosen route differs from the alternatives; we
 * don't keep the alternatives, so halfway is the v1 rule (decisions log).
 *
 * @param waypoint null when the pickup is close enough that any road will do
 */
public record NavigationHint(GeoPoint origin, GeoPoint waypoint, GeoPoint destination) {

    /** Below this distance to the pickup, no waypoint: there's hardly a choice of road. */
    public static final double WAYPOINT_FROM_METERS = 1_000;

    public NavigationHint {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(destination, "destination");
    }

    /** From the car at {@code fromIndex} (at {@code carAt}) to route point {@code pickupIndex}. */
    public static NavigationHint along(Route route, GeoPoint carAt, int fromIndex, int pickupIndex) {
        if (fromIndex > pickupIndex) {
            throw new IllegalArgumentException("the car is past the pickup");
        }
        double from = route.point(fromIndex).offsetMeters();
        double to = route.point(pickupIndex).offsetMeters();
        GeoPoint pickup = route.position(pickupIndex);
        if (to - from < WAYPOINT_FROM_METERS) {
            return new NavigationHint(carAt, null, pickup);
        }
        int middle = fromIndex;
        while (route.point(middle).offsetMeters() < (from + to) / 2) {
            middle++;
        }
        return new NavigationHint(carAt, route.position(middle), pickup);
    }

    public NavigationHint withoutWaypoint() {
        return new NavigationHint(origin, null, destination);
    }

    public Optional<GeoPoint> optionalWaypoint() {
        return Optional.ofNullable(waypoint);
    }
}
