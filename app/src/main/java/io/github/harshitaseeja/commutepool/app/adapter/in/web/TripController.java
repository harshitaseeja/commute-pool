package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.PublishTrip;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Drivers publish trips. {@code PUT} with a client-chosen id: sending the same request twice
 * leaves one trip, which is what HTTP promises for PUT.
 */
@RestController
class TripController {

    /**
     * One vertex of the route the driver chose, with free-flow seconds from the start, and
     * whether a car may stop on the road from it to the next vertex (from the routing engine's
     * road tags; true if left out: ADR-0012).
     */
    record RouteVertex(double lat, double lon, double seconds, Boolean stopAllowed) {
        Vertex toVertex() {
            return new Vertex(new GeoPoint(lat, lon), seconds, stopAllowed == null || stopAllowed);
        }
    }

    record PublishTripRequest(UUID driverId, Instant departure, int seats, List<RouteVertex> route) {
        PublishTripRequest {
            Objects.requireNonNull(driverId, "driverId");
            Objects.requireNonNull(departure, "departure");
            Objects.requireNonNull(route, "route");
            if (route.size() > Route.MAX_POINTS || route.contains(null)) {
                throw new IllegalArgumentException("route must have at most " + Route.MAX_POINTS + " vertices, none null");
            }
        }
    }

    /**
     * The driver's own view of what they published. {@code stopNumberOffset} turns a route point
     * index into the stop number riders see ({@link StopNumbers}): only the driver is told it.
     */
    record TripResponse(UUID id, Instant departure, int seats, int routePoints, double lengthMeters,
                        int stopNumberOffset) {
        static TripResponse of(Trip trip, int stopNumberOffset) {
            return new TripResponse(trip.id().value(), trip.departure(), trip.seatCapacity(),
                    trip.route().points().size(), trip.route().lengthMeters(), stopNumberOffset);
        }
    }

    private final PublishTrip publishTrip;
    private final StopNumbers stopNumbers;

    TripController(PublishTrip publishTrip, StopNumbers stopNumbers) {
        this.publishTrip = publishTrip;
        this.stopNumbers = stopNumbers;
    }

    @PutMapping("/trips/{tripId}")
    ResponseEntity<TripResponse> publish(@PathVariable UUID tripId, @RequestBody PublishTripRequest request) {
        List<Vertex> route = request.route().stream().map(RouteVertex::toVertex).toList();
        PublishTrip.Result result = publishTrip.publish(
                new PublishTrip.Command(new TripId(tripId), new DriverId(request.driverId()), route, request.departure(),
                        request.seats()));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TripResponse.of(result.trip(), stopNumbers.offset(result.trip().id())));
    }
}
