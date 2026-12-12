package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryLiveAdaptersTest {

    private static final Instant T = Instant.parse("2026-12-14T03:00:00Z");
    private final TripId trip = new TripId(UUID.randomUUID());

    @Test
    void positionsExpireAfterTheirTtl() {
        PositionFix fix = new PositionFix(new GeoPoint(12.95, 77.6), T, 3, false);
        InMemoryLivePositions fresh = new InMemoryLivePositions(Duration.ofMinutes(30), Clock.fixed(T.plusSeconds(60), ZoneOffset.UTC));
        InMemoryLivePositions stale = new InMemoryLivePositions(Duration.ofMinutes(30),
                Clock.fixed(T.plus(Duration.ofMinutes(31)), ZoneOffset.UTC));
        fresh.put(trip, fix);
        stale.put(trip, fix);

        assertThat(fresh.latest(trip)).contains(fix);
        assertThat(stale.latest(trip)).isEmpty();
        stale.evictExpired();
        assertThat(stale.size()).isZero();
    }

    @Test
    void feedDeliversToTheTripsListenersOnlyAndForgetsEmptyTrips() {
        InProcessLiveFeed feed = new InProcessLiveFeed();
        List<LiveEvent> heard = new ArrayList<>();
        LiveFeed.Subscription sub = feed.subscribe(trip, heard::add);
        LiveEvent mine = new LiveEvent.Started(trip, T);

        feed.publish(mine);
        feed.publish(new LiveEvent.Started(new TripId(UUID.randomUUID()), T));
        sub.close();
        sub.close();
        feed.publish(mine);

        assertThat(heard).containsExactly(mine);
        assertThat(feed.watched(trip)).isFalse();
    }

    @Test
    void aFailingListenerDoesNotStopTheOthers() {
        InProcessLiveFeed feed = new InProcessLiveFeed();
        List<LiveEvent> heard = new ArrayList<>();
        feed.subscribe(trip, e -> {
            throw new IllegalStateException("broken watcher");
        });
        feed.subscribe(trip, heard::add);

        feed.publish(new LiveEvent.Started(trip, T));

        assertThat(heard).hasSize(1);
    }
}
