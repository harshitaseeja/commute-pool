package io.github.harshitaseeja.commutepool.simulator.publish;

import io.github.harshitaseeja.commutepool.simulator.files.RouteRecord;
import io.github.harshitaseeja.commutepool.simulator.sampling.Direction;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class TripPublisherTest {

    private static final RouteRecord TRIP = new RouteRecord(UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "HSR", "Manyata", Direction.MORNING, LocalTime.of(8, 30), 3,
            List.of(new RouteRecord.Vertex(12.95, 77.6, 0), new RouteRecord.Vertex(12.96, 77.61, 90.5)), null);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 14);

    @Test
    void sendsTheBodyTheApiExpectsAtTheDaysId() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://api");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://api/trips/" + TripPublisher.idOnDay(TRIP, DAY)))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("""
                        {"departure": "2026-12-14T03:00:00Z", "seats": 3,
                         "route": [{"lat": 12.95, "lon": 77.6, "seconds": 0.0}, {"lat": 12.96, "lon": 77.61, "seconds": 90.5}]}"""))
                .andRespond(withStatus(HttpStatus.CREATED));

        int status = new TripPublisher(builder.build()).publish(TRIP, DAY, ZoneId.of("Asia/Kolkata"));

        assertThat(status).isEqualTo(201);
        server.verify();
    }

    @Test
    void eachDayGetsItsOwnTripIdAndADayIsStable() {
        assertThat(TripPublisher.idOnDay(TRIP, DAY)).isEqualTo(TripPublisher.idOnDay(TRIP, DAY))
                .isNotEqualTo(TripPublisher.idOnDay(TRIP, DAY.plusDays(1)))
                .isNotEqualTo(TRIP.id());
    }
}
