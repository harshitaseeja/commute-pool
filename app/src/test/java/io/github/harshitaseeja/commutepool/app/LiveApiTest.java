package io.github.harshitaseeja.commutepool.app;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A live trip end to end over real HTTP: a rider watches through server-sent events while the
 * driver starts, reports positions, and boards them with their PIN, until the drop.
 *
 * <p>The road runs east along latitude 12.95 from 77.60 (~10.8 km, a point every 50 m); the rider
 * is picked up at point 12 (~600 m in) and dropped at point 30 (~1.5 km in). The driver already
 * has a small privacy zone around the start (400 m), so the stretch is visible, and close enough
 * that the car can plausibly reach it within the 30 s the server allows phone clocks to run ahead.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "commute-pool.scheduling.enabled=false")
@Import(PostgresContainer.class)
class LiveApiTest {

    private static final double STEP_DEGREES = 0.1 / 216; // 50 m of longitude at 12.95° N, near enough
    private static final int PICKUP = 12;
    private static final int DROP = 30;

    @Autowired
    JdbcClient jdbc;

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final UUID trip = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();
    private final UUID booking = UUID.randomUUID();
    private final UUID rider = UUID.randomUUID();
    private final BlockingQueue<String> events = new LinkedBlockingQueue<>();
    private Stream<String> stream;

    @AfterEach
    void closeStream() {
        if (stream != null) {
            stream.close();
        }
    }

    private HttpResponse<String> send(String method, String path, String json, String driverId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (driverId != null) {
            request.header("X-Driver-Id", driverId);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** A 400 m zone centred on the start: it shields the start, so Start draws no bigger one there. */
    private void smallZoneAroundTheStart() {
        jdbc.sql("insert into privacy_zone (driver_id, centre_lat, centre_lon, radius_m) values (?, 12.95, 77.60, 400)")
                .param(driver).update();
    }

    private String publishAndBook() throws Exception {
        Instant departure = Instant.now().plus(Duration.ofMinutes(5)).truncatedTo(ChronoUnit.SECONDS);
        HttpResponse<String> published = send("PUT", "/trips/" + trip, """
                {"driverId": "%s", "departure": "%s", "seats": 2,
                 "route": [{"lat": 12.95, "lon": 77.60, "seconds": 0}, {"lat": 12.95, "lon": 77.70, "seconds": 1084}]}
                """.formatted(driver, departure), null);
        assertThat(published.statusCode()).isEqualTo(201);
        // Riders book by stop number (route index + a secret offset only the driver is told).
        int offset = JsonPath.read(published.body(), "$.stopNumberOffset");
        HttpResponse<String> booked = send("PUT", "/trips/" + trip + "/bookings/" + booking, """
                {"riderId": "%s", "pickupIndex": %d, "dropIndex": %d, "seats": 1}""".formatted(rider, offset + PICKUP, offset + DROP),
                null);
        assertThat(booked.statusCode()).isEqualTo(201);
        return JsonPath.read(booked.body(), "$.pin");
    }

    private void watch(UUID asRider) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:%d/trips/%s/bookings/%s/live?riderId=%s"
                .formatted(port, trip, booking, asRider))).header("Accept", "text/event-stream").build();
        HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        assertThat(response.statusCode()).isEqualTo(200);
        stream = response.body();
        Thread.ofVirtual().start(() -> stream.filter(l -> l.startsWith("data:")).forEach(l -> events.add(l.substring(5))));
    }

    private String nextEvent() throws InterruptedException {
        String event = events.poll(10, TimeUnit.SECONDS);
        assertThat(event).as("an update within 10 s").isNotNull();
        return event;
    }

    private String state(String event) {
        return JsonPath.read(event, "$.state");
    }

    private HttpResponse<String> reportAt(int index, Instant at) throws Exception {
        return send("POST", "/trips/" + trip + "/positions", String.format(Locale.ROOT,
                "{\"lat\": 12.95, \"lon\": %.7f, \"at\": \"%s\", \"accuracyMeters\": 8}",
                77.60 + index * STEP_DEGREES, at), driver.toString());
    }

    @Test
    void aRiderFollowsTheirTripFromWaitingToDrop() throws Exception {
        String pin = publishAndBook();
        smallZoneAroundTheStart();
        watch(rider);
        assertThat(state(nextEvent())).isEqualTo("NOT_STARTED");

        assertThat(send("POST", "/trips/" + trip + "/start", null, driver.toString()).statusCode()).isEqualTo(200);
        assertThat(state(nextEvent())).isEqualTo("ON_THE_WAY");

        Instant now = Instant.now();
        assertThat(reportAt(10, now).statusCode()).isEqualTo(202);
        String live = nextEvent();
        assertThat(state(live)).isEqualTo("LIVE");
        assertThat((String) JsonPath.read(live, "$.mapsUrl")).startsWith("https://www.google.com/maps/dir/?api=1");

        assertThat(send("POST", "/trips/" + trip + "/bookings/" + booking + "/board", """
                {"pin": "%s"}""".formatted(wrong(pin)), driver.toString()).statusCode()).isEqualTo(422);
        assertThat(send("POST", "/trips/" + trip + "/bookings/" + booking + "/board", """
                {"pin": "%s"}""".formatted(pin), driver.toString()).statusCode()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(nextEvent(), "$.boarded")).isTrue();

        reportAt(DROP, now.plusSeconds(29)); // ~1 km in 29 s: under the 40 m/s jump check
        assertThat(state(nextEvent())).isEqualTo("ENDED");
    }

    @Test
    void strangersAreRefused() throws Exception {
        publishAndBook();
        String stranger = UUID.randomUUID().toString();

        assertThat(send("POST", "/trips/" + trip + "/start", null, stranger).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/trips/%s/bookings/%s/live?riderId=%s".formatted(trip, booking, stranger), null, null)
                .statusCode()).as("looks like no booking at all").isEqualTo(404);
        assertThat(reportAt(10, Instant.now()).statusCode()).as("not started").isEqualTo(409);
    }

    @Test
    void aBookingCanNotUseRawRouteIndices() throws Exception {
        publishAndBook();
        HttpResponse<String> raw = send("PUT", "/trips/" + trip + "/bookings/" + UUID.randomUUID(), """
                {"riderId": "%s", "pickupIndex": 40, "dropIndex": 80, "seats": 1}""".formatted(UUID.randomUUID()), null);

        assertThat(raw.statusCode()).isEqualTo(400);
    }

    @Test
    void theDriverSeesNoPinAndNoShowWaitsForTheGrace() throws Exception {
        publishAndBook();
        send("POST", "/trips/" + trip + "/start", null, driver.toString());
        reportAt(PICKUP, Instant.now());

        HttpResponse<String> arrived = send("POST", "/trips/" + trip + "/bookings/" + booking + "/arrived", null,
                driver.toString());
        HttpResponse<String> tooSoon = send("POST", "/trips/" + trip + "/bookings/" + booking + "/no-show", null,
                driver.toString());

        assertThat(arrived.statusCode()).isEqualTo(200);
        assertThat(arrived.body()).doesNotContain("pin");
        assertThat(tooSoon.statusCode()).isEqualTo(409);
    }

    private static String wrong(String pin) {
        return pin.equals("0000") ? "0001" : "0000";
    }
}
