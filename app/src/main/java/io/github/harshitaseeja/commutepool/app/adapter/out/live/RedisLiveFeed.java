package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * {@link LiveFeed} across servers through Redis pub/sub, one channel per trip (ADR-0010).
 *
 * <p>Publishing goes to Redis only; every server, this one included, hears it back from Redis and
 * hands it to its local listeners through an {@link InProcessLiveFeed}. A server subscribes to a
 * trip's channel while it has at least one local watcher of it, so Redis sends each event only to
 * servers that need it.
 *
 * <p>Pub/sub is at most once, which the port allows: a missed move is replaced by the next one
 * ~10 s later. The listener only hands events to the local feed, whose listeners never block, so
 * a slow rider can't back up Redis's output buffer for this server.
 */
public final class RedisLiveFeed implements LiveFeed, MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisLiveFeed.class);
    private static final String PREFIX = "live:trip:";

    private final StringRedisTemplate redis;
    private final RedisMessageListenerContainer container;
    private final InProcessLiveFeed local = new InProcessLiveFeed();

    public RedisLiveFeed(StringRedisTemplate redis, RedisMessageListenerContainer container) {
        this.redis = Objects.requireNonNull(redis, "redis");
        this.container = Objects.requireNonNull(container, "container");
    }

    @Override
    public void publish(LiveEvent event) {
        redis.convertAndSend(channel(event.tripId()), LiveCodec.encode(event));
    }

    @Override
    public synchronized Subscription subscribe(TripId trip, Consumer<LiveEvent> listener) {
        if (!local.watched(trip)) {
            container.addMessageListener(this, new ChannelTopic(channel(trip)));
        }
        Subscription inner = local.subscribe(trip, listener);
        return () -> unsubscribe(trip, inner);
    }

    /** From Redis, on the container's thread: decode and hand to this server's watchers. */
    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            local.publish(LiveCodec.decodeEvent(new String(message.getBody(), StandardCharsets.UTF_8)));
        } catch (RuntimeException e) {
            log.warn("Dropping a live event that couldn't be read", e);
        }
    }

    private synchronized void unsubscribe(TripId trip, Subscription inner) {
        inner.close();
        if (!local.watched(trip)) {
            container.removeMessageListener(this, new ChannelTopic(channel(trip)));
        }
    }

    private static String channel(TripId trip) {
        return PREFIX + trip.value();
    }
}
