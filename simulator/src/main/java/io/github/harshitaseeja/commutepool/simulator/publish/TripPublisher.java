package io.github.harshitaseeja.commutepool.simulator.publish;

import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Publishes one routed trip through the API's {@code PUT /trips/{id}}, like any driver's app would. */
public final class TripPublisher {

    /** The request body of {@code PUT /trips/{id}}: vertices as objects, as the API expects. */
    record Body(UUID driverId, Instant departure, int seats, List<ApiVertex> route) {
    }

    record ApiVertex(double lat, double lon, double seconds, boolean stopAllowed) {
    }

    private final RestClient api;

    public TripPublisher(RestClient api) {
        this.api = api;
    }

    /** @return the HTTP status: 201 created, 200 already there, anything else a failure to look at */
    public int publish(RouteRecord trip, LocalDate day, ZoneId zone) {
        Instant departure = day.atTime(trip.departure()).atZone(zone).toInstant();
        try {
            return api.put().uri("/trips/{id}", idOnDay(trip, day))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new Body(trip.driverId(), departure, trip.seats(), apiRoute(trip)))
                    .retrieve().toBodilessEntity().getStatusCode().value();
        } catch (RestClientResponseException e) {
            return e.getStatusCode().value();
        }
    }

    private static List<ApiVertex> apiRoute(RouteRecord trip) {
        return trip.route().stream().map(v -> new ApiVertex(v.lat(), v.lon(), v.seconds(), v.stopAllowed())).toList();
    }

    /**
     * The trip's id on {@code day}: the same file published on two days gives two trips, and the
     * same file published twice on one day gives the same trip (a retry).
     */
    static UUID idOnDay(RouteRecord trip, LocalDate day) {
        return UUID.nameUUIDFromBytes((trip.id() + "@" + day).getBytes(StandardCharsets.UTF_8));
    }
}
