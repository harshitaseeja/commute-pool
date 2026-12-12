package io.github.harshitaseeja.commutepool.simulator.files;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.harshitaseeja.commutepool.simulator.routing.TimedPoint;
import io.github.harshitaseeja.commutepool.simulator.sampling.Direction;
import io.github.harshitaseeja.commutepool.simulator.sampling.PlannedTrip;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * One line of a routes file: a routed trip, ready to publish. Departure is a local (IST) time and
 * the id is the trip's id <em>within the scenario</em>; the publisher chooses the day and derives a
 * per-day id from both, so one file serves every simulated "tomorrow".
 */
public record RouteRecord(UUID id, String home, String hub, Direction direction, LocalTime departure, int seats,
                          List<Vertex> route, UUID driverId) {

    /**
     * A vertex, written as a compact {@code [lat, lon, seconds, stop]} array. {@code stop}: may a
     * car stop on the road from here to the next vertex; files written before M3 leave it out,
     * which means yes.
     */
    @JsonFormat(shape = JsonFormat.Shape.ARRAY)
    public record Vertex(double lat, double lon, double seconds, Boolean stop) {
        public Vertex(double lat, double lon, double seconds) {
            this(lat, lon, seconds, null);
        }

        public boolean stopAllowed() {
            return stop == null || stop;
        }
    }

    /** Routes files written before M2 have no driver: each such trip gets a driver of its own. */
    public RouteRecord {
        route = List.copyOf(route);
        if (driverId == null) {
            driverId = UUID.nameUUIDFromBytes(("driver-of:" + id).getBytes(StandardCharsets.UTF_8));
        }
    }

    public static RouteRecord of(PlannedTrip trip, List<TimedPoint> points) {
        List<Vertex> route = points.stream()
                .map(p -> new Vertex(round(p.lat(), 6), round(p.lon(), 6), round(p.seconds(), 1), p.stopAllowed()))
                .toList();
        return new RouteRecord(trip.id(), trip.home(), trip.hub(), trip.direction(), trip.departure(), trip.seats(), route,
                trip.driverId());
    }

    /** Free-flow seconds for the whole route. */
    public double durationSeconds() {
        return route.getLast().seconds();
    }

    private static double round(double value, int decimals) {
        double scale = Math.pow(10, decimals);
        return Math.round(value * scale) / scale;
    }
}
