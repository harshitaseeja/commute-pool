package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LivePositions;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link LivePositions} in this server's memory: right for a single server (framing §11, the
 * demo host). Several servers share positions through {@link RedisLivePositions} instead.
 *
 * <p>An entry older than {@code ttl} counts as gone, and {@link #evictExpired} (run on a timer)
 * removes it, so a trip that stops reporting leaves nothing behind.
 */
public final class InMemoryLivePositions implements LivePositions, Sweepable {

    private final Map<TripId, PositionFix> latest = new ConcurrentHashMap<>();
    private final Duration ttl;
    private final Clock clock;

    public InMemoryLivePositions(Duration ttl, Clock clock) {
        this.ttl = Objects.requireNonNull(ttl, "ttl");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Optional<PositionFix> latest(TripId trip) {
        return Optional.ofNullable(latest.get(trip)).filter(this::fresh);
    }

    /** Keeps the newer fix: two reports racing (a phone's retry) can't store the older one. */
    @Override
    public void put(TripId trip, PositionFix fix) {
        latest.merge(trip, fix, (old, now) -> now.at().isAfter(old.at()) ? now : old);
    }

    /** Drops every expired entry. */
    @Override
    public void evictExpired() {
        latest.values().removeIf(fix -> !fresh(fix));
    }

    public int size() {
        return latest.size();
    }

    private boolean fresh(PositionFix fix) {
        return fix.at().plus(ttl).isAfter(clock.instant());
    }
}
