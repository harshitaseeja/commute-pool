package io.github.harshitaseeja.commutepool.app;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The demo profile over real HTTP: the per-visitor booking cap, and "watch a trip" replaying a
 * booking for tomorrow, sped up, through the live stream to the drop.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "commute-pool.scheduling.enabled=false", "commute-pool.traffic.model=empty-roads",
        "commute-pool.demo.replays.speed=60", "commute-pool.retention.enabled=false",
        "commute-pool.demo.admin-token=test-admin-token", "commute-pool.demo.writes-per-minute-per-ip=100"})
@ActiveProfiles("demo")
@Import(PostgresContainer.class)
class DemoApiTest {

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final UUID rider = UUID.randomUUID();
    private Stream<String> stream;

    @AfterEach
    void close() {
        if (stream != null) {
            stream.close();
        }
    }

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        return send(method, path, json, "");
    }

    private HttpResponse<String> send(String method, String path, String json, String adminToken) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (!adminToken.isEmpty()) {
            request.header("X-Demo-Admin-Token", adminToken);
        }
        return http.send(request
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    /** A trip tomorrow on the eastbound test road; returns its stop-number offset. */
    private int publish(UUID trip) throws Exception {
        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        HttpResponse<String> published = send("PUT", "/trips/" + trip, tripJson(tomorrow), "test-admin-token");
        assertThat(published.statusCode()).isEqualTo(201);
        return JsonPath.read(published.body(), "$.stopNumberOffset");
    }

    private static String tripJson(Instant departure) {
        return """
                {"driverId": "%s", "departure": "%s", "seats": 2,
                 "route": [{"lat": 12.95, "lon": 77.60, "seconds": 0}, {"lat": 12.95, "lon": 77.70, "seconds": 1084}]}
                """.formatted(UUID.randomUUID(), departure);
    }

    @Test
    void visitorsCanNotDrive() throws Exception {
        Instant tomorrow = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        assertThat(send("PUT", "/trips/" + UUID.randomUUID(), tripJson(tomorrow)).statusCode()).isEqualTo(403);
        assertThat(send("PUT", "/trips/" + UUID.randomUUID(), tripJson(tomorrow), "wrong").statusCode()).isEqualTo(403);
        assertThat(send("POST", "/trips/" + UUID.randomUUID() + "/positions", "{}").statusCode()).isEqualTo(403);
        assertThat(send("PUT", "/trips/" + UUID.randomUUID(), tripJson(Instant.now().plus(30, ChronoUnit.DAYS)),
                "test-admin-token").statusCode()).as("too far ahead").isEqualTo(400);
    }

    private HttpResponse<String> book(UUID trip, int offset, UUID booking) throws Exception {
        return send("PUT", "/trips/" + trip + "/bookings/" + booking, """
                {"riderId": "%s", "pickupIndex": %d, "dropIndex": %d, "seats": 1}""".formatted(rider, offset + 12, offset + 30));
    }

    @Test
    void aVisitorMayHoldThreeBookings() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            UUID trip = UUID.randomUUID();
            statuses.add(book(trip, publish(trip), UUID.randomUUID()).statusCode());
        }

        assertThat(statuses).containsExactly(201, 201, 201, 409);
    }

    @Test
    void theMapPageIsRecheckedOnEveryLoad() throws Exception {
        HttpResponse<String> page = send("GET", "/", null);
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.headers().firstValue("Cache-Control")).hasValue("no-cache");
    }

    @Test
    void featuresTellThePageThatReplaysAreOn() throws Exception {
        HttpResponse<String> features = send("GET", "/features", null);
        assertThat(features.statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(features.body(), "$.replays")).isTrue();
    }

    @Test
    void aBookingForTomorrowCanBeWatchedNowAsAReplay() throws Exception {
        UUID trip = UUID.randomUUID();
        UUID booking = UUID.randomUUID();
        book(trip, publish(trip), booking);

        HttpResponse<String> replay = send("POST", "/demo/replays", """
                {"riderId": "%s", "tripId": "%s", "bookingId": "%s"}""".formatted(rider, trip, booking));
        assertThat(replay.statusCode()).isEqualTo(201);
        String copy = JsonPath.read(replay.body(), "$.tripId");
        String copyBooking = JsonPath.read(replay.body(), "$.bookingId");

        List<String> states = watchUntilEnded(copy, copyBooking);
        assertThat(states).contains("LIVE").last().isEqualTo("ENDED");
    }

    private List<String> watchUntilEnded(String trip, String booking) throws Exception {
        HttpResponse<Stream<String>> response = http.send(HttpRequest.newBuilder(URI.create(
                        "http://localhost:%d/trips/%s/bookings/%s/live?riderId=%s".formatted(port, trip, booking, rider)))
                .header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofLines());
        assertThat(response.statusCode()).isEqualTo(200);
        stream = response.body();
        BlockingQueue<String> events = new LinkedBlockingQueue<>();
        Thread.ofVirtual().start(() -> stream.filter(l -> l.startsWith("data:")).forEach(l -> events.add(l.substring(5))));
        List<String> states = new ArrayList<>();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (Instant.now().isBefore(deadline)) {
            String event = events.poll(5, TimeUnit.SECONDS);
            if (event != null) {
                states.add(JsonPath.read(event, "$.state"));
                if ("ENDED".equals(states.getLast())) {
                    break;
                }
            }
        }
        return states;
    }
}
