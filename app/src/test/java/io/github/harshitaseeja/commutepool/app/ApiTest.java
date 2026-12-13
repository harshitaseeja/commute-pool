package io.github.harshitaseeja.commutepool.app;

import com.jayway.jsonpath.JsonPath;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The HTTP API end to end, against a real Postgres: publish → search → book, and the error cases.
 *
 * <p>The test road runs east along latitude 12.95 from 77.60 to 77.70 (~10.8 km at 10 m/s). The
 * rider lives ~110 m north of it at 77.62 and works ~110 m north of it at 77.69.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainer.class)
class ApiTest {

    private static final UUID DRIVER = UUID.randomUUID();
    private static final Instant DEPARTURE = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    Trips trips;

    @Autowired
    Transactions transactions;

    private static String tripJson(int seats) {
        return """
                {"driverId": "%s", "departure": "%s", "seats": %d,
                 "route": [{"lat": 12.95, "lon": 77.60, "seconds": 0}, {"lat": 12.95, "lon": 77.70, "seconds": 1084}]}
                """.formatted(DRIVER, DEPARTURE, seats);
    }

    /** Each published trip's stop-number offset, as its driver is told (StopNumbers). */
    private final Map<UUID, Integer> stopNumberOffsets = new HashMap<>();

    private MvcTestResult publish(UUID tripId, String json) {
        MvcTestResult result = mvc.put().uri("/trips/{id}", tripId).contentType(MediaType.APPLICATION_JSON).content(json)
                .exchange();
        if (result.getResponse().getStatus() / 100 == 2) {
            stopNumberOffsets.put(tripId, JsonPath.read(responseBody(result), "$.stopNumberOffset"));
        }
        return result;
    }

    private static String responseBody(MvcTestResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private MvcTestResult search() {
        // Leave 2 minutes after departure; the car reaches the rider ~3.5 minutes after departure.
        return mvc.get().uri("/rides?fromLat=12.951&fromLon=77.62&toLat=12.951&toLon=77.69&leaveAt={t}",
                DEPARTURE.plusSeconds(120)).exchange();
    }

    /**
     * Books route points {@code pickup..drop} by their stop numbers. A trip this test never
     * published gets numbers above any offset, so the API looks the trip up (and finds nothing).
     */
    private MvcTestResult book(UUID tripId, UUID bookingId, UUID riderId, int pickup, int drop) {
        int offset = stopNumberOffsets.getOrDefault(tripId, 1_000_000);
        return bookStops(tripId, bookingId, riderId, offset + pickup, offset + drop);
    }

    /** Books by stop numbers as search shows them. */
    private MvcTestResult bookStops(UUID tripId, UUID bookingId, UUID riderId, int pickup, int drop) {
        return mvc.put().uri("/trips/{t}/bookings/{b}", tripId, bookingId).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"riderId": "%s", "pickupIndex": %d, "dropIndex": %d, "seats": 1}""".formatted(riderId, pickup, drop))
                .exchange();
    }

    /** The first number a JSON path filter matches in the response body. */
    private static int firstInt(MvcTestResult result, String path) throws UnsupportedEncodingException {
        List<Integer> matches = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        return matches.getFirst();
    }

    @Test
    void publishSearchAndBook() throws UnsupportedEncodingException {
        UUID tripId = UUID.randomUUID();
        assertThat(publish(tripId, tripJson(1))).hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.routePoints").isEqualTo(218);

        MvcTestResult found = search();
        assertThat(found).hasStatusOk();
        assertThat(found).bodyJson().extractingPath("$.offers[?(@.tripId == '%s')].matchPercent".formatted(tripId))
                .asArray().singleElement().isEqualTo(99);
        // The road from pickup to drop, for the map: the test road is straight, so just its two ends.
        assertThat(found).bodyJson().extractingPath("$.offers[?(@.tripId == '%s')].path".formatted(tripId))
                .asArray().singleElement().asString().hasSizeBetween(10, 24);
        int pickup = firstInt(found, "$.offers[?(@.tripId == '%s')].pickup.index".formatted(tripId));
        int drop = firstInt(found, "$.offers[?(@.tripId == '%s')].drop.index".formatted(tripId));

        UUID bookingId = UUID.randomUUID();
        UUID rider = UUID.randomUUID();
        assertThat(bookStops(tripId, bookingId, rider, pickup, drop)).hasStatus(HttpStatus.CREATED)
                .bodyJson().extractingPath("$.status").isEqualTo("CONFIRMED");

        // The same request again (a retry after a timeout): the same booking, not a second one.
        assertThat(bookStops(tripId, bookingId, rider, pickup, drop)).hasStatus(HttpStatus.OK);

        // The only seat is taken over that stretch now.
        assertThat(bookStops(tripId, UUID.randomUUID(), UUID.randomUUID(), pickup, drop))
                .hasStatus(HttpStatus.CONFLICT).bodyJson().extractingPath("$.title").isEqualTo("No seats left");
        assertThat(search()).bodyJson().extractingPath("$.offers[?(@.tripId == '%s')]".formatted(tripId))
                .asArray().isEmpty();
    }

    @Test
    void featuresSayReplaysAreOffWhereTheyAre() {
        assertThat(mvc.get().uri("/features").exchange()).hasStatusOk()
                .bodyJson().extractingPath("$.replays").isEqualTo(false);
    }

    @Test
    void publishingTheSameTripTwiceKeepsOne() {
        UUID tripId = UUID.randomUUID();
        assertThat(publish(tripId, tripJson(2))).hasStatus(HttpStatus.CREATED);
        assertThat(publish(tripId, tripJson(2))).hasStatus(HttpStatus.OK);
        assertThat(publish(tripId, tripJson(3))).as("same id, different trip").hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.title").isEqualTo("Id already in use");
    }

    @Test
    void aRiderCanBookATripOnlyOnce() {
        UUID tripId = UUID.randomUUID();
        UUID rider = UUID.randomUUID();
        publish(tripId, tripJson(3));
        assertThat(book(tripId, UUID.randomUUID(), rider, 40, 190)).hasStatus(HttpStatus.CREATED);

        assertThat(book(tripId, UUID.randomUUID(), rider, 40, 190)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.title").isEqualTo("Already booked");
    }

    @Test
    void aBookingIdCanOnlyBeUsedOnce() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        publish(first, tripJson(2));
        publish(second, tripJson(2));
        UUID bookingId = UUID.randomUUID();
        assertThat(book(first, bookingId, UUID.randomUUID(), 40, 190)).hasStatus(HttpStatus.CREATED);

        assertThat(book(second, bookingId, UUID.randomUUID(), 40, 190)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.title").isEqualTo("Id already in use");
    }

    @Test
    void aBookingThatWaitsTooLongForTheTripGetsRetryAfter() throws Exception {
        UUID tripId = UUID.randomUUID();
        publish(tripId, tripJson(2));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transactions.inTransaction(() -> {
            trips.lockById(new TripId(tripId), Instant.now());
            locked.countDown();
            awaitQuietly(release);
            return null;
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        MvcTestResult busy = book(tripId, UUID.randomUUID(), UUID.randomUUID(), 40, 190);

        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        assertThat(busy).hasStatus(HttpStatus.SERVICE_UNAVAILABLE).hasHeader("Retry-After", "1");
    }

    @Test
    void bookingAnUnknownTripIsNotFound() {
        assertThat(book(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 0, 5)).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.title").isEqualTo("Trip not found");
    }

    @Test
    void impossibleRequestsAreBadRequests() {
        UUID tripId = UUID.randomUUID();
        publish(tripId, tripJson(1));

        assertThat(book(tripId, UUID.randomUUID(), UUID.randomUUID(), 5, 5)).as("empty stretch")
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(book(tripId, UUID.randomUUID(), UUID.randomUUID(), 5, 9_999)).as("past the end of the route")
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(publish(UUID.randomUUID(), tripJson(7))).as("too many seats").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(publish(UUID.randomUUID(), "{\"seats\": 1}")).as("no departure or route")
                .hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(publish(UUID.randomUUID(), tripJson(1).replace("\"route\": [", "\"route\": [null, ")))
                .as("a null route vertex").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/rides?fromLat=12.951&fromLon=77.62&toLat=12.951&toLon=77.69&laterMinutes=1000000&leaveAt="
                + DEPARTURE)).as("a window that would scan everything").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/rides?fromLat=95&fromLon=77.62&toLat=12.95&toLon=77.69&leaveAt=" + DEPARTURE))
                .as("impossible latitude").hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(mvc.get().uri("/rides?fromLat=12.95")).as("missing parameters").hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void searchExplainsWhyTripsDidNotMatch() {
        // A day of its own, so no other test's trips are in the window.
        Instant ownDay = DEPARTURE.plus(2, ChronoUnit.DAYS);
        publish(UUID.randomUUID(), tripJson(3).replace(DEPARTURE.toString(), ownDay.toString()));

        // Going west: the trip goes east, so it can't help.
        MvcTestResult wrongWay = mvc.get().uri("/rides?fromLat=12.951&fromLon=77.69&toLat=12.951&toLon=77.62&leaveAt={t}",
                ownDay.plusSeconds(600)).exchange();

        assertThat(wrongWay).bodyJson().extractingPath("$.tripsConsidered").isEqualTo(1);
        assertThat(wrongWay).bodyJson().extractingPath("$.rejections").isEqualTo(Map.of("NOT_TOWARDS_DESTINATION", 1));
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
