package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.LiveTrip;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.trip.NotTheDriverException;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Use case: the driver's phone reports where the car is, every ~10 s (framing §8.3). The hot path
 * of live trips: ~1–3k reports a second at the Tier B peak, so it touches no database, only the
 * in-memory {@link LiveTripRegistry}, the latest-position store and the feed (ADR-0010).
 *
 * <p>The privacy rule is applied here, before fan-out: a fix inside a privacy zone is stored for
 * the driver's own use but published without its position.
 */
public final class ReportPosition {

    /** A report older than this is dropped: a phone flushing a backlog after a tunnel. */
    public static final Duration TOO_OLD = Duration.ofMinutes(2);
    /** Phone clocks drift; a report this far in the future is still believed. */
    public static final Duration CLOCK_SKEW = Duration.ofSeconds(30);
    /** A fix the phone itself says is vaguer than this is dropped (Uber: urban error is often 50 m+). */
    public static final double WORST_ACCURACY_METERS = 100;
    /** Faster than this since the last fix (~145 km/h) is a GPS jump, not driving: dropped. */
    public static final double FASTEST_METERS_PER_SECOND = 40;

    /** What happened to the report. {@code accepted} false: stale or out of order, dropped. */
    public record Result(boolean accepted, int progressIndex, boolean hidden) {
    }

    private final LiveTripRegistry registry;
    private final LivePositions positions;
    private final LiveFeed feed;
    private final ServiceArea area;
    private final Clock clock;

    public ReportPosition(LiveTripRegistry registry, LivePositions positions, LiveFeed feed, ServiceArea area,
                          Clock clock) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.feed = Objects.requireNonNull(feed, "feed");
        this.area = Objects.requireNonNull(area, "area");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @param at when the phone took the fix
     * @throws TripRuleException        if the trip hasn't started (or doesn't exist)
     * @throws NotTheDriverException    if {@code driver} doesn't drive it
     * @throws IllegalArgumentException if the point is outside the service area or {@code at} is in the future
     */
    public Result report(TripId tripId, DriverId driver, GeoPoint point, Instant at) {
        return report(tripId, driver, point, at, 0);
    }

    /**
     * @param accuracyMeters the phone's own estimate of the fix's error (0 if unknown)
     */
    public Result report(TripId tripId, DriverId driver, GeoPoint point, Instant at, double accuracyMeters) {
        if (!(accuracyMeters >= 0 && Double.isFinite(accuracyMeters))) {
            throw new IllegalArgumentException("accuracy must be a finite number of metres >= 0: " + accuracyMeters);
        }
        LiveTrip live = registry.find(tripId).orElseThrow(() -> new TripRuleException("trip " + tripId.value() + " isn't live"));
        if (!live.driverId().equals(driver)) {
            throw new NotTheDriverException(tripId, driver);
        }
        area.requireInside(point, "position");
        Instant now = clock.instant();
        if (at.isAfter(now.plus(CLOCK_SKEW))) {
            throw new IllegalArgumentException("position is from the future: " + at);
        }
        Optional<PositionFix> last = positions.latest(tripId);
        if (!believable(point, at, accuracyMeters, last.orElse(null), now)) {
            return new Result(false, last.map(PositionFix::progressIndex).orElse(0), false);
        }
        PositionFix fix = live.locate(point, at, last.orElse(null));
        positions.put(tripId, fix);
        feed.publish(LiveEvent.Moved.of(tripId, fix));
        return new Result(true, fix.progressIndex(), fix.hidden());
    }

    /** Not too old, newer than the last fix, precise enough, and no teleporting since the last fix. */
    private static boolean believable(GeoPoint point, Instant at, double accuracyMeters, PositionFix last, Instant now) {
        if (at.isBefore(now.minus(TOO_OLD)) || accuracyMeters > WORST_ACCURACY_METERS) {
            return false;
        }
        if (last == null) {
            return true;
        }
        double seconds = Duration.between(last.at(), at).toMillis() / 1000.0;
        return seconds > 0 && Distance.meters(last.point(), point) <= FASTEST_METERS_PER_SECOND * seconds;
    }
}
