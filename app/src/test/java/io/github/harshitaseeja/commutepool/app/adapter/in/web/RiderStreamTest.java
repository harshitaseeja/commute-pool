package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.app.adapter.out.live.InProcessLiveFeed;
import io.github.harshitaseeja.commutepool.application.LivePositions;
import io.github.harshitaseeja.commutepool.application.LiveTripRegistry;
import io.github.harshitaseeja.commutepool.application.PrivacyZones;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.application.WatchTrip;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.live.Watcher;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** The stream's failure handling: a broken store must end the stream, not leave it hanging. */
class RiderStreamTest {

    private static final Instant NOW = Instant.parse("2026-12-14T03:00:00Z");

    private final TripId trip = new TripId(UUID.randomUUID());
    private final Watcher startedTrip = new Watcher(trip, new BookingId(UUID.randomUUID()), new SeatInterval(10, 20),
            BookingStatus.CONFIRMED, NOW, true);

    /** A {@code Trips} whose every call fails, as with the database down. */
    private static Trips brokenTrips() {
        return (Trips) Proxy.newProxyInstance(Trips.class.getClassLoader(), new Class<?>[]{Trips.class}, (p, m, a) -> {
            throw new IllegalStateException("database down");
        });
    }

    private static final class NoZones implements PrivacyZones {
        @Override
        public List<PrivacyZone> of(DriverId driver) {
            return List.of();
        }

        @Override
        public void add(DriverId driver, PrivacyZone zone) {
        }

        @Override
        public void lockDriver(DriverId driver) {
        }
    }

    private static final class NoPositions implements LivePositions {
        @Override
        public Optional<PositionFix> latest(TripId t) {
            return Optional.empty();
        }

        @Override
        public void put(TripId t, PositionFix fix) {
        }
    }

    private static final class RecordingEmitter extends SseEmitter {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Throwable> error = new AtomicReference<>();

        @Override
        public synchronized void completeWithError(Throwable ex) {
            error.set(ex);
            done.countDown();
        }

        @Override
        public synchronized void complete() {
            done.countDown();
        }
    }

    @Test
    void aFailureEndsTheStreamWithAnErrorAndUnsubscribes() throws Exception {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        LiveTripRegistry registry = new LiveTripRegistry(brokenTrips(), new NoZones(), TrafficModel.EMPTY_ROADS, clock, 10);
        WatchTrip watchTrip = new WatchTrip(brokenTrips(), registry, new NoPositions(), clock);
        InProcessLiveFeed feed = new InProcessLiveFeed();
        RecordingEmitter emitter = new RecordingEmitter();

        new RiderStream(watchTrip, startedTrip, emitter).start(feed);

        assertThat(emitter.done.await(5, TimeUnit.SECONDS)).as("the stream ended").isTrue();
        assertThat(emitter.error.get()).hasMessageContaining("database down");
        Thread.sleep(100); // close() runs just after completeWithError, on the stream's thread
        assertThat(feed.watched(trip)).as("unsubscribed").isFalse();
    }
}
