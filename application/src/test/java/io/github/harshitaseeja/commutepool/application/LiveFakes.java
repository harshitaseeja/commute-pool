package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** Simple fakes for the live-trip ports. */
final class LiveFakes {

    private LiveFakes() {
    }

    static final class Zones implements PrivacyZones {
        final Map<DriverId, List<PrivacyZone>> byDriver = new HashMap<>();

        @Override
        public List<PrivacyZone> of(DriverId driver) {
            return List.copyOf(byDriver.getOrDefault(driver, List.of()));
        }

        @Override
        public void add(DriverId driver, PrivacyZone zone) {
            byDriver.computeIfAbsent(driver, d -> new ArrayList<>()).add(zone);
        }

        int locks;

        @Override
        public void lockDriver(DriverId driver) {
            locks++;
        }
    }

    static final class Positions implements LivePositions {
        final Map<TripId, PositionFix> latest = new HashMap<>();

        @Override
        public Optional<PositionFix> latest(TripId trip) {
            return Optional.ofNullable(latest.get(trip));
        }

        @Override
        public void put(TripId trip, PositionFix fix) {
            latest.put(trip, fix);
        }
    }

    /** Records what was published and delivers it to subscribers at once. */
    static final class Feed implements LiveFeed {
        final List<LiveEvent> published = new ArrayList<>();
        private final Map<TripId, List<Consumer<LiveEvent>>> listeners = new HashMap<>();

        @Override
        public void publish(LiveEvent event) {
            published.add(event);
            listeners.getOrDefault(event.tripId(), List.of()).forEach(l -> l.accept(event));
        }

        @Override
        public Subscription subscribe(TripId trip, Consumer<LiveEvent> listener) {
            listeners.computeIfAbsent(trip, t -> new ArrayList<>()).add(listener);
            return () -> listeners.get(trip).remove(listener);
        }

        @SuppressWarnings("unchecked")
        <E extends LiveEvent> List<E> of(Class<E> type) {
            return (List<E>) published.stream().filter(type::isInstance).toList();
        }
    }

    /** A clock the test moves by hand. */
    static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void set(Instant instant) {
            now = instant;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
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
