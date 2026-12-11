package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.PublishTrip;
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

    /** One vertex of the route the driver chose, with free-flow seconds from the start. */
    record RouteVertex(double lat, double lon, double seconds) {
    }

    record PublishTripRequest(Instant departure, int seats, List<RouteVertex> route) {
        PublishTripRequest {
            Objects.requireNonNull(departure, "departure");
            Objects.requireNonNull(route, "route");
            if (route.size() > Route.MAX_POINTS || route.contains(null)) {
                throw new IllegalArgumentException("route must have at most " + Route.MAX_POINTS + " vertices, none null");
            }
        }
    }

    record TripResponse(UUID id, Instant departure, int seats, int routePoints, double lengthMeters) {
        static TripResponse of(Trip trip) {
            return new TripResponse(trip.id().value(), trip.departure(), trip.seatCapacity(),
                    trip.route().points().size(), trip.route().lengthMeters());
        }
    }

    private final PublishTrip publishTrip;

    TripController(PublishTrip publishTrip) {
        this.publishTrip = publishTrip;
    }

    @PutMapping("/trips/{tripId}")
    ResponseEntity<TripResponse> publish(@PathVariable UUID tripId, @RequestBody PublishTripRequest request) {
        List<Vertex> route = request.route().stream()
                .map(v -> new Vertex(new GeoPoint(v.lat(), v.lon()), v.seconds()))
                .toList();
        PublishTrip.Result result = publishTrip.publish(
                new PublishTrip.Command(new TripId(tripId), route, request.departure(), request.seats()));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(TripResponse.of(result.trip()));
    }
}
