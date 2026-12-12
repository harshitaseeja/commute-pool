package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveTrip;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The {@link LiveTrip} of each started trip, kept in memory once loaded: a position report or a
 * watcher's update never reads the database (ADR-0010). What it holds never changes after the
 * start, so every server can load its own copy without coordinating.
 *
 * <p>Least recently used first out, past {@code capacity}. A trip found not to be live (not
 * started, or no such trip) is remembered as such for {@link #NOT_LIVE_FOR}, so reports to a
 * wrong or unstarted trip can't make every request load a whole trip (review of M2).
 */
public final class LiveTripRegistry {

    private final Trips trips;
    private final PrivacyZones zones;
    private final TrafficModel traffic;
    private final Clock clock;
    /** How long "not live" is believed before looking again. */
    public static final Duration NOT_LIVE_FOR = Duration.ofSeconds(10);

    private final Map<TripId, LiveTrip> cache;
    private final Map<TripId, Instant> notLiveUntil;

    public LiveTripRegistry(Trips trips, PrivacyZones zones, TrafficModel traffic, Clock clock, int capacity) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.zones = Objects.requireNonNull(zones, "zones");
        this.traffic = Objects.requireNonNull(traffic, "traffic");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive: " + capacity);
        }
        this.cache = lru(capacity);
        this.notLiveUntil = lru(capacity);
    }

    private static <V> Map<TripId, V> lru(int capacity) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<TripId, V> eldest) {
                return size() > capacity;
            }
        };
    }

    /** The live view of the trip, if it exists and has started. */
    public Optional<LiveTrip> find(TripId id) {
        LiveTrip cached = cached(id);
        if (cached != null) {
            return Optional.of(cached);
        }
        Instant now = clock.instant();
        if (knownNotLive(id, now)) {
            return Optional.empty();
        }
        Optional<LiveTrip> loaded = trips.findById(id, now).filter(t -> t.startedAt().isPresent()).map(this::live);
        loaded.ifPresentOrElse(this::remember, () -> rememberNotLive(id, now));
        return loaded;
    }

    /** The live view of a trip just started, kept without reading it back. */
    public LiveTrip started(Trip trip) {
        LiveTrip live = live(trip);
        remember(live);
        return live;
    }

    private LiveTrip live(Trip trip) {
        return LiveTrip.of(trip, zones.of(trip.driverId()), traffic);
    }

    private synchronized LiveTrip cached(TripId id) {
        return cache.get(id);
    }

    private synchronized void remember(LiveTrip live) {
        cache.put(live.tripId(), live);
        notLiveUntil.remove(live.tripId());
    }

    private synchronized boolean knownNotLive(TripId id, Instant now) {
        Instant until = notLiveUntil.get(id);
        return until != null && now.isBefore(until);
    }

    private synchronized void rememberNotLive(TripId id, Instant now) {
        notLiveUntil.put(id, now.plus(NOT_LIVE_FOR));
    }
}
