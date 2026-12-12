package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LivePositions;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link LivePositions} in Redis, shared by every server: one key per live trip holding only its
 * latest fix, which Redis expires by itself {@code ttl} after the last write (no location history,
 * framing §8.3).
 */
public final class RedisLivePositions implements LivePositions {

    private static final String PREFIX = "live:pos:";

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public RedisLivePositions(StringRedisTemplate redis, Duration ttl) {
        this.redis = Objects.requireNonNull(redis, "redis");
        this.ttl = Objects.requireNonNull(ttl, "ttl");
    }

    @Override
    public Optional<PositionFix> latest(TripId trip) {
        return Optional.ofNullable(redis.opsForValue().get(key(trip))).map(LiveCodec::decodeFix);
    }

    @Override
    public void put(TripId trip, PositionFix fix) {
        redis.opsForValue().set(key(trip), LiveCodec.encode(fix), ttl);
    }

    private static String key(TripId trip) {
        return PREFIX + trip.value();
    }
}
