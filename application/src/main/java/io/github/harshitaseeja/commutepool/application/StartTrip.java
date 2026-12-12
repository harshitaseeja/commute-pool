package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;

/**
 * Use case: the driver presses Start (framing §5, §8.3). ETAs now count from this moment, booked
 * riders can watch the car, and the driver's privacy zones around the route's two ends exist
 * before the first position is shared.
 */
public final class StartTrip {

    /** When the trip started, and whether this call started it (false for a retry). */
    public record Result(Instant startedAt, boolean started) {
    }

    private final Trips trips;
    private final Transactions transactions;
    private final PrivacyZones zones;
    private final LiveTripRegistry registry;
    private final LiveFeed feed;
    private final RandomGenerator random;
    private final Clock clock;

    public StartTrip(Trips trips, Transactions transactions, PrivacyZones zones, LiveTripRegistry registry,
                     LiveFeed feed, RandomGenerator random, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.zones = Objects.requireNonNull(zones, "zones");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.feed = Objects.requireNonNull(feed, "feed");
        this.random = Objects.requireNonNull(random, "random");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @throws TripNotFoundException                                            if there is no such trip
     * @throws io.github.harshitaseeja.commutepool.trip.NotTheDriverException if {@code driver} doesn't drive it
     * @throws io.github.harshitaseeja.commutepool.trip.TripRuleException     outside the start window
     */
    public Result start(TripId tripId, DriverId driver) {
        Started started = transactions.inTransaction(() -> startLocked(tripId, driver));
        Instant startedAt = started.trip().startedAt().orElseThrow();
        // After the commit, so no watcher hears of a start that was rolled back. A retry
        // publishes again, which is harmless: every event carries the whole state.
        registry.started(started.trip());
        feed.publish(new LiveEvent.Started(tripId, startedAt));
        return new Result(startedAt, started.now());
    }

    private record Started(Trip trip, boolean now) {
    }

    private Started startLocked(TripId tripId, DriverId driver) {
        Instant now = clock.instant();
        Trip trip = trips.lockById(tripId, now).orElseThrow(() -> new TripNotFoundException(tripId));
        boolean startedNow = trip.start(driver, now);
        if (startedNow) {
            Route route = trip.route();
            zones.lockDriver(driver);
            ensureZones(driver, List.of(route.position(0), route.position(route.lastIndex())));
            trips.markStarted(tripId, now);
        }
        return new Started(trip, startedNow);
    }

    /** A zone for each end of the route that no existing zone of this driver already shields. */
    private void ensureZones(DriverId driver, List<GeoPoint> ends) {
        List<PrivacyZone> existing = zones.of(driver);
        for (GeoPoint end : ends) {
            if (existing.stream().noneMatch(z -> z.shields(end))) {
                PrivacyZone zone = PrivacyZone.around(end, random);
                zones.add(driver, zone);
                existing = append(existing, zone);
            }
        }
    }

    private static List<PrivacyZone> append(List<PrivacyZone> zones, PrivacyZone zone) {
        return Stream.concat(zones.stream(), Stream.of(zone)).toList();
    }
}
