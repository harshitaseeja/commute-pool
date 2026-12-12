package io.github.harshitaseeja.commutepool.testing;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The shared test world: roads near latitude 12.95 in Bengaluru, driven at 10 m/s on empty roads,
 * densified to 50 m. The driver leaves at 08:30 IST (03:00 UTC). 0.01° of longitude here is
 * about 1.08 km.
 */
public final class TestTrips {

    public static final Instant DEPARTURE = Instant.parse("2026-12-14T03:00:00Z"); // 08:30 IST
    public static final double SPEED = 10.0;
    public static final double SPACING = 50.0;

    public static final GeoPoint WEST_END = new GeoPoint(12.95, 77.60);
    public static final GeoPoint EAST_END = new GeoPoint(12.95, 77.70);

    private TestTrips() {
    }

    /** A road through {@code points} at {@link #SPEED}, densified to {@link #SPACING}. */
    public static Route road(StopPolicy stops, GeoPoint... points) {
        List<Vertex> vertices = new ArrayList<>();
        double offset = 0;
        for (int i = 0; i < points.length; i++) {
            if (i > 0) {
                offset += Distance.meters(points[i - 1], points[i]);
            }
            vertices.add(new Vertex(points[i], offset / SPEED));
        }
        return Route.densify(vertices, SPACING, stops);
    }

    public static Trip trip(int seats, Route route) {
        return Trip.publish(TestIds.tripId(), TestIds.driverId(), route, DEPARTURE, seats);
    }

    public static Trip trip(int seats, GeoPoint... points) {
        return trip(seats, road(StopPolicy.ANYWHERE, points));
    }

    /** West to east along latitude 12.95, from longitude 77.60 to 77.70, about 10.8 km. */
    public static Trip eastbound(int seats) {
        return trip(seats, WEST_END, EAST_END);
    }

    /**
     * A route of exactly {@code count} points and no densification, for seat tests that only
     * care about indices.
     */
    public static Route routeOfPoints(int count) {
        List<Vertex> vertices = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            vertices.add(new Vertex(new GeoPoint(12.95, 77.60 + i * 0.0001), i));
        }
        return Route.densify(vertices, 1_000, StopPolicy.ANYWHERE);
    }

    /** The first point at or east of {@code lon}. */
    public static RoutePoint firstPointEastOf(Route route, double lon) {
        return route.points().stream().filter(p -> p.point().lon() >= lon).findFirst().orElseThrow();
    }

    /**
     * Marks a booking a no-show the way a driver must: start the trip at its departure if it
     * hasn't started, arrive at the pickup, wait out the grace period, mark.
     */
    public static void markNoShow(Trip trip, BookingId id) {
        trip.start(trip.driverId(), trip.departure());
        Booking booking = trip.bookings().stream().filter(b -> b.id().equals(id)).findFirst().orElseThrow();
        GeoPoint pickup = trip.route().position(booking.interval().fromIndex());
        Instant arrived = trip.expectedDeparture();
        trip.driverArrived(id, trip.driverId(), pickup, arrived);
        trip.markNoShow(id, trip.driverId(), pickup, arrived, arrived.plus(Trip.NO_SHOW_GRACE));
    }
}
