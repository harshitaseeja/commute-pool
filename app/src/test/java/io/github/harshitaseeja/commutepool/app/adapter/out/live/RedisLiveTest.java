package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.testcontainers.containers.GenericContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The Redis adapters against a real Redis, as two servers would use them. */
class RedisLiveTest {

    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.4-alpine").withExposedPorts(6379);
    private static LettuceConnectionFactory connections;
    private static StringRedisTemplate redis;

    private final TripId trip = new TripId(UUID.randomUUID());

    @BeforeAll
    static void startRedis() {
        REDIS.start();
        connections = new LettuceConnectionFactory(new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379)));
        connections.afterPropertiesSet();
        connections.start();
        redis = new StringRedisTemplate(connections);
    }

    @AfterAll
    static void stopRedis() {
        connections.destroy();
        REDIS.stop();
    }

    private static RedisMessageListenerContainer container() {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        container.afterPropertiesSet();
        container.start();
        return container;
    }

    @Test
    void anEventPublishedOnOneServerReachesWatchersOnAnother() throws Exception {
        RedisLiveFeed serverA = new RedisLiveFeed(redis, container());
        RedisLiveFeed serverB = new RedisLiveFeed(redis, container());
        BlockingQueue<LiveEvent> heardOnB = new LinkedBlockingQueue<>();
        LiveFeed.Subscription sub = serverB.subscribe(trip, heardOnB::add);
        LiveEvent moved = new LiveEvent.Moved(trip, Instant.parse("2026-12-14T03:00:00Z"), 7, new GeoPoint(12.95, 77.6));

        LiveEvent heard = publishUntilHeard(serverA, moved, heardOnB);

        assertThat(heard).isEqualTo(moved);
        sub.close();
    }

    @Test
    void anotherTripsEventsAreNotDelivered() throws Exception {
        RedisLiveFeed server = new RedisLiveFeed(redis, container());
        BlockingQueue<LiveEvent> heard = new LinkedBlockingQueue<>();
        server.subscribe(trip, heard::add);
        TripId other = new TripId(UUID.randomUUID());
        LiveEvent mine = new LiveEvent.Started(trip, Instant.EPOCH);

        server.publish(new LiveEvent.Started(other, Instant.EPOCH));
        publishUntilHeard(server, mine, heard);

        assertThat(heard).isEmpty(); // only "mine" arrived, and publishUntilHeard took it
    }

    @Test
    void aServerWithNoWatchersLeftStopsHearingTheTrip() throws Exception {
        RedisMessageListenerContainer container = container();
        RedisLiveFeed server = new RedisLiveFeed(redis, container);
        BlockingQueue<LiveEvent> heard = new LinkedBlockingQueue<>();
        LiveFeed.Subscription first = server.subscribe(trip, heard::add);
        LiveFeed.Subscription second = server.subscribe(trip, heard::add);
        publishUntilHeard(server, new LiveEvent.Started(trip, Instant.EPOCH), heard);
        heard.clear();

        first.close();
        assertThat(redis.convertAndSend("live:trip:" + trip.value(), "S|" + trip.value() + "|0"))
                .as("still one local watcher").isEqualTo(1);
        second.close();
        Thread.sleep(300); // unsubscribing in Redis is asynchronous too
        Long receivers = redis.convertAndSend("live:trip:" + trip.value(), "S|" + trip.value() + "|0");

        assertThat(receivers).as("no server subscribed to the channel any more").isZero();
    }

    @Test
    void positionsAreSharedAndExpire() throws Exception {
        RedisLivePositions positions = new RedisLivePositions(redis, Duration.ofMillis(300));
        PositionFix fix = new PositionFix(new GeoPoint(12.95, 77.6), Instant.parse("2026-12-14T03:00:00Z"), 9, false);

        positions.put(trip, fix);

        assertThat(new RedisLivePositions(redis, Duration.ofMinutes(1)).latest(trip)).contains(fix);
        Thread.sleep(600);
        assertThat(positions.latest(trip)).isEmpty();
    }

    /**
     * Subscribing in Redis completes asynchronously, so the first publish may come too early:
     * pub/sub is at most once. Publish again until the watcher hears it, as the next report would.
     */
    private static LiveEvent publishUntilHeard(RedisLiveFeed from, LiveEvent event, BlockingQueue<LiveEvent> heard)
            throws InterruptedException {
        for (int attempt = 0; attempt < 50; attempt++) {
            from.publish(event);
            LiveEvent got = heard.poll(100, TimeUnit.MILLISECONDS);
            if (got != null) {
                heard.removeIf(event::equals);
                return got;
            }
        }
        throw new AssertionError("never heard " + event);
    }
}
