package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.DriverSchedule;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What the live path needs to know about a started trip, none of which changes once it has
 * started: who drives, the route, when it started, the traffic factor, and the privacy zones.
 * Built once per trip and kept in memory, so a position report never touches the database
 * (ADR-0010).
 */
public record LiveTrip(TripId tripId, DriverId driverId, Route route, Instant startedAt, double trafficFactor,
                       List<PrivacyZone> zones) {

    public LiveTrip {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(driverId, "driverId");
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(startedAt, "startedAt");
        zones = List.copyOf(zones);
    }

    /** The live view of {@code trip}, which must have started. */
    public static LiveTrip of(Trip trip, List<PrivacyZone> zones, TrafficModel traffic) {
        Instant startedAt = trip.startedAt()
                .orElseThrow(() -> new IllegalArgumentException("trip " + trip.id().value() + " hasn't started"));
        double factor = DriverSchedule.of(trip, traffic).trafficFactor();
        return new LiveTrip(trip.id(), trip.driverId(), trip.route(), startedAt, factor, zones);
    }

    /** The fix for a GPS report, given the last fix (null before the first). */
    public PositionFix locate(GeoPoint point, Instant at, PositionFix last) {
        int from = last == null ? 0 : last.progressIndex();
        Instant since = last == null ? startedAt : last.at();
        int progress = RouteProgress.advance(route, from, point, Duration.between(since, at).toMillis() / 1000.0);
        return new PositionFix(point, at, progress, hides(point));
    }

    public boolean hides(GeoPoint point) {
        return zones.stream().anyMatch(z -> z.covers(point));
    }

    /**
     * When the car is expected at route point {@code index}: from the latest fix if there is one
     * (time of the fix + the rest of the free-flow time × traffic factor), else from the start.
     * A point already passed gets the time of the fix.
     */
    public Instant etaAt(int index, CarProgress latest) {
        double secondsFromStart = route.point(index).freeFlowSeconds();
        if (latest == null) {
            return startedAt.plusMillis(Math.round(secondsFromStart * trafficFactor * 1000));
        }
        double left = Math.max(0, secondsFromStart - route.point(latest.progressIndex()).freeFlowSeconds());
        return latest.at().plusMillis(Math.round(left * trafficFactor * 1000));
    }
}
