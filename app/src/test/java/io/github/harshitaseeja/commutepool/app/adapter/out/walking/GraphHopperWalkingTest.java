package io.github.harshitaseeja.commutepool.app.adapter.out.walking;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.StraightLineWalking;
import io.github.harshitaseeja.commutepool.matching.Walk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The adapter against a stub GraphHopper: caching per origin, and every way of falling back. */
class GraphHopperWalkingTest {

    private static final GeoPoint ORIGIN = new GeoPoint(12.9121, 77.6446);
    private static final GeoPoint ELSEWHERE = new GeoPoint(12.95, 77.60);
    private static final StraightLineWalking STRAIGHT = StraightLineWalking.withDetour(1.3);

    private final AtomicInteger calls = new AtomicInteger();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-14T03:00:00Z"));
    private HttpServer server;

    /** A tree from {@code origin}: a 12-edge path due east, 50 m an edge. */
    private static String eastwardTree(GeoPoint origin) {
        StringBuilder csv = new StringBuilder(WalkingTree.HEADER).append('\n');
        csv.append(String.format(Locale.ROOT, "%.7f,%.7f,0,null,null,0%n", origin.lon(), origin.lat()));
        GeoPoint previous = origin;
        for (int i = 1; i <= 12; i++) {
            GeoPoint next = Distance.moved(origin, Math.PI / 2, 50.0 * i);
            csv.append(String.format(Locale.ROOT, "%.7f,%.7f,%d,%.7f,%.7f,%d%n", next.lon(), next.lat(), 50 * i,
                    previous.lon(), previous.lat(), 50 * (i - 1)));
            previous = next;
        }
        return csv.toString();
    }

    /** A stub answering each request with (status, body) from the request's origin. */
    private GraphHopperWalking start(Function<GeoPoint, Reply> replies) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/spt", exchange -> answer(exchange, replies));
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        return new GraphHopperWalking(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build(),
                "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(500), 1.3, STRAIGHT, 10, clock);
    }

    private record Reply(int status, String body, long stallMillis) {
        static Reply ok(String body) {
            return new Reply(200, body, 0);
        }
    }

    private void answer(HttpExchange exchange, Function<GeoPoint, Reply> replies) throws IOException {
        calls.incrementAndGet();
        String point = exchange.getRequestURI().getQuery().replaceAll(".*point=([^&]+).*", "$1");
        String[] ll = point.split(",");
        Reply reply = replies.apply(new GeoPoint(Double.parseDouble(ll[0]), Double.parseDouble(ll[1])));
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(reply.status(), body.length);
        try {
            Thread.sleep(reply.stallMillis()); // headers sent, body late
            exchange.getResponseBody().write(body);
        } catch (InterruptedException | IOException e) {
            // the client gave up
        }
        exchange.close();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** A point on the path, {@code meters} from the origin: the walk there is exactly that. */
    private static GeoPoint alongThePath(double meters) {
        return Distance.moved(ORIGIN, Math.PI / 2, meters);
    }

    @Test
    void walksOnTheTreeWithOneRequestPerOrigin() throws IOException {
        GraphHopperWalking walking = start(o -> Reply.ok(eastwardTree(o)));

        Walk first = walking.walk(ORIGIN, alongThePath(420)).orElseThrow();
        walking.walk(ORIGIN, alongThePath(100));
        walking.walk(ORIGIN, alongThePath(300));

        assertThat(first.meters()).isCloseTo(420, within(0.5));
        assertThat(calls).hasValue(1);
        assertThat(walking.fallbacks()).isZero();
    }

    @Test
    void aPickupNearNoEdgeGetsTheStraightLineNotNothing() throws IOException {
        GraphHopperWalking walking = start(o -> Reply.ok(eastwardTree(o)));
        GeoPoint offThePath = Distance.moved(ORIGIN, 0, 400); // 400 m north: no edge near

        assertThat(walking.walk(ORIGIN, offThePath)).isEqualTo(STRAIGHT.walk(ORIGIN, offThePath));
    }

    @Test
    void anOriginGraphHopperRefusesFallsBackAloneWithoutTrippingTheBreaker() throws IOException {
        GraphHopperWalking walking = start(o -> o.equals(ORIGIN) ? new Reply(400, "{\"message\":\"Cannot find point\"}", 0)
                : Reply.ok(eastwardTree(o)));

        walking.walk(ORIGIN, alongThePath(100));
        walking.walk(ORIGIN, alongThePath(200)); // remembered: not asked again
        Walk elsewhere = walking.walk(ELSEWHERE, Distance.moved(ELSEWHERE, Math.PI / 2, 100)).orElseThrow();

        assertThat(calls).as("the refused origin once, then the other").hasValue(2);
        assertThat(elsewhere.meters()).isCloseTo(100, within(1.0));
    }

    @Test
    void aTinyIslandTreeIsNotTrusted() throws IOException {
        String island = WalkingTree.HEADER + "\n77.6446,12.9121,0,null,null,0\n77.6450,12.9121,43,77.6446,12.9121,0\n";
        GraphHopperWalking walking = start(o -> Reply.ok(island));
        GeoPoint pickup = Distance.moved(ORIGIN, Math.PI / 2, 300);

        assertThat(walking.walk(ORIGIN, pickup)).isEqualTo(STRAIGHT.walk(ORIGIN, pickup));
    }

    @Test
    void aStalledBodyTimesOutAndTripsTheBreaker() throws IOException {
        GraphHopperWalking walking = start(o -> new Reply(200, eastwardTree(o), 2_000));
        GeoPoint pickup = alongThePath(200);

        long started = System.nanoTime();
        assertThat(walking.walk(ORIGIN, pickup)).isEqualTo(STRAIGHT.walk(ORIGIN, pickup));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1_500));

        walking.walk(ELSEWHERE, pickup);
        assertThat(calls).as("cooling off: not asked again").hasValue(1);
    }

    @Test
    void garbageTripsTheBreakerAndItRecovers() throws IOException {
        AtomicInteger round = new AtomicInteger();
        GraphHopperWalking walking = start(o -> round.get() == 0 ? Reply.ok("not,a,tree\n1,2,3") : Reply.ok(eastwardTree(o)));

        walking.walk(ORIGIN, alongThePath(100));
        walking.walk(ELSEWHERE, alongThePath(100));
        assertThat(calls).hasValue(1);

        round.set(1);
        clock.now = clock.now.plus(GraphHopperWalking.COOL_OFF).plusSeconds(1);
        assertThat(walking.walk(ORIGIN, alongThePath(100)).orElseThrow().meters()).isCloseTo(100, within(0.5));
    }

    @Test
    void afterTheCoolOffOnlyOneRequestProbesAStillDeadGraphHopper() throws Exception {
        GraphHopperWalking walking = start(o -> new Reply(200, eastwardTree(o), 2_000)); // stalls past the timeout
        walking.walk(ORIGIN, alongThePath(100)); // trips the breaker
        clock.now = clock.now.plus(GraphHopperWalking.COOL_OFF).plusSeconds(1);

        java.util.List<Thread> searches = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            GeoPoint origin = Distance.moved(ELSEWHERE, 0, 100.0 * i);
            searches.add(Thread.ofVirtual().start(() -> walking.walk(origin, alongThePath(100))));
        }
        for (Thread t : searches) {
            t.join();
        }

        assertThat(calls).as("the first failure, then a single probe").hasValue(2);
    }

    @Test
    void onceAProbeSucceedsEveryoneUsesGraphHopperAgain() throws Exception {
        AtomicInteger round = new AtomicInteger();
        GraphHopperWalking walking = start(o -> round.get() == 0 ? new Reply(500, "", 0) : Reply.ok(eastwardTree(o)));
        walking.walk(ORIGIN, alongThePath(100)); // trips the breaker
        round.set(1);
        clock.now = clock.now.plus(GraphHopperWalking.COOL_OFF).plusSeconds(1);
        walking.walk(ORIGIN, alongThePath(100)); // the probe: succeeds

        java.util.List<Thread> searches = new java.util.ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            GeoPoint origin = Distance.moved(ELSEWHERE, 0, 100.0 * i);
            searches.add(Thread.ofVirtual().start(() -> walking.walk(origin, Distance.moved(origin, Math.PI / 2, 100))));
        }
        for (Thread t : searches) {
            t.join();
        }

        assertThat(calls).as("the failure, the probe, then all four").hasValue(6);
    }

    @Test
    void aRefusedOriginAsAProbeStillShowsGraphHopperIsUp() throws Exception {
        AtomicInteger round = new AtomicInteger();
        GraphHopperWalking walking = start(o -> round.get() == 0 ? new Reply(500, "", 0)
                : o.equals(ORIGIN) ? new Reply(400, "{}", 0) : Reply.ok(eastwardTree(o)));
        walking.walk(ORIGIN, alongThePath(100)); // 500: trips the breaker
        round.set(1);
        clock.now = clock.now.plus(GraphHopperWalking.COOL_OFF).plusSeconds(1);
        walking.walk(ORIGIN, alongThePath(100)); // probe gets a 400: alive

        Thread a = Thread.ofVirtual().start(() -> walking.walk(ELSEWHERE, Distance.moved(ELSEWHERE, Math.PI / 2, 100)));
        Thread b = Thread.ofVirtual().start(() -> {
            GeoPoint other = Distance.moved(ELSEWHERE, 0, 300);
            walking.walk(other, Distance.moved(other, Math.PI / 2, 100));
        });
        a.join();
        b.join();

        assertThat(calls).as("both fetched: no longer half-open").hasValue(4);
    }

    private static final class MutableClock extends Clock {
        volatile Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
