package io.github.harshitaseeja.commutepool.simulator.live;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** The few API calls a live trip makes, over the JDK's HTTP client (it holds thousands of streams). */
final class LiveApi {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String base;
    private final JsonMapper json;

    LiveApi(String base, JsonMapper json) {
        this.base = base;
        this.json = json;
    }

    /** How many route points the server made of a published route, and the trip's stop-number offset. */
    record Published(int routePoints, int stopNumberOffset) {
    }

    Published publish(UUID trip, UUID driver, Instant departure, int seats, Object route) throws IOException, InterruptedException {
        String body = json.writeValueAsString(Map.of("driverId", driver, "departure", departure.toString(), "seats", seats,
                "route", route));
        JsonNode reply = json.readTree(send("PUT", "/trips/" + trip, body, null, 201).body());
        return new Published(reply.get("routePoints").asInt(), reply.get("stopNumberOffset").asInt());
    }

    void book(UUID trip, UUID booking, UUID rider, int pickup, int drop) throws IOException, InterruptedException {
        send("PUT", "/trips/" + trip + "/bookings/" + booking, """
                {"riderId": "%s", "pickupIndex": %d, "dropIndex": %d, "seats": 1}""".formatted(rider, pickup, drop), null, 201);
    }

    void start(UUID trip, UUID driver) throws IOException, InterruptedException {
        send("POST", "/trips/" + trip + "/start", null, driver, 200);
    }

    /** @return the HTTP status */
    int report(UUID trip, UUID driver, double lat, double lon, Instant at) throws IOException, InterruptedException {
        String body = String.format(Locale.ROOT, "{\"lat\":%.6f,\"lon\":%.6f,\"at\":\"%s\",\"accuracyMeters\":10}", lat, lon, at);
        return http.send(request("POST", "/trips/" + trip + "/positions", body, driver), HttpResponse.BodyHandlers.discarding())
                .statusCode();
    }

    /** Opens a rider's event stream and hands each {@code data:} line to {@code onData} until it ends. */
    void watch(UUID trip, UUID booking, UUID rider, Consumer<String> onData) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/trips/%s/bookings/%s/live?riderId=%s"
                .formatted(trip, booking, rider))).header("Accept", "text/event-stream").build();
        HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        if (response.statusCode() != 200) {
            throw new IOException("watch got HTTP " + response.statusCode());
        }
        try (Stream<String> lines = response.body()) {
            lines.filter(l -> l.startsWith("data:")).forEach(l -> onData.accept(l.substring(5)));
        }
    }

    private HttpResponse<String> send(String method, String path, String body, UUID driver, int expected)
            throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request(method, path, body, driver), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != expected) {
            throw new IOException(method + " " + path + " got HTTP " + response.statusCode() + ": " + response.body());
        }
        return response;
    }

    private HttpRequest request(String method, String path, String body, UUID driver) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (driver != null) {
            b.header("X-Driver-Id", driver.toString());
        }
        return b.build();
    }
}
