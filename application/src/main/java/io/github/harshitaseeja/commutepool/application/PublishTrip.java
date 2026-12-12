package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * Use case: a driver publishes a trip along a route they chose (framing §5).
 *
 * <p>The caller chooses the trip id, so publishing is idempotent: the simulator or a driver's app
 * retrying after a timeout gets the same trip, not two.
 */
public final class PublishTrip {

    /** Pickup and drop positions are this fine (framing §6, ADR-0002). */
    public static final double ROUTE_SPACING_METERS = 50;

    /**
     * No pickup or drop this close (straight line) to either end of the route, which is usually
     * the driver's home or office: search results never show the driver's doorstep (ADR-0011).
     */
    public static final double DOORSTEP_METERS = 300;

    /**
     * The longest drive on empty roads we accept. Search relies on it: with the worst traffic a
     * model may report, no trip lasts longer than {@code MAX_FREE_FLOW × TrafficModel.MAX_FACTOR}.
     */
    public static final Duration MAX_FREE_FLOW = Duration.ofHours(2);

    /**
     * Trips are published at most this far ahead: commutes are planned days ahead, not years,
     * and a trip for 2099 would outlive every retention rule (review of M4).
     */
    public static final Duration MAX_AHEAD = Duration.ofDays(7);

    /**
     * What the driver sends: the routing engine's polyline with free-flow times, when, how many seats.
     * The departure is kept to the second: people plan in minutes, and the database stores less
     * than nanoseconds, so a finer time wouldn't survive a round trip (and a retry would look different).
     */
    public record Command(TripId tripId, DriverId driverId, List<Vertex> route, Instant departure, int seats) {
        public Command {
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(driverId, "driverId");
            departure = Objects.requireNonNull(departure, "departure").truncatedTo(ChronoUnit.SECONDS);
            route = List.copyOf(route);
        }
    }

    /** The trip, and whether this call created it (false for a retry of the same publish). */
    public record Result(Trip trip, boolean created) {
    }

    private final Trips trips;
    private final Transactions transactions;
    private final StopPolicy stops;
    private final ServiceArea area;
    private final Clock clock;

    public PublishTrip(Trips trips, Transactions transactions, StopPolicy stops, ServiceArea area, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.stops = Objects.requireNonNull(stops, "stops");
        this.area = Objects.requireNonNull(area, "area");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @throws IllegalArgumentException if the departure has passed, the route leaves the service
     *                                  area, or the route or seats are invalid
     * @throws TripIdInUseException     if the id is already used for a different trip
     */
    public Result publish(Command command) {
        Instant now = clock.instant();
        if (command.departure().isBefore(now)) {
            throw new IllegalArgumentException("departure is in the past: " + command.departure());
        }
        if (command.departure().isAfter(now.plus(MAX_AHEAD))) {
            throw new IllegalArgumentException("departure is more than " + MAX_AHEAD.toDays() + " days ahead");
        }
        command.route().forEach(v -> area.requireInside(v.point(), "route point"));
        Route route = Route.densify(command.route(), ROUTE_SPACING_METERS, stops.and(awayFromTheEnds(command.route())));
        if (route.freeFlowSeconds() > MAX_FREE_FLOW.toSeconds()) {
            throw new IllegalArgumentException("route takes longer than " + MAX_FREE_FLOW.toMinutes()
                    + " minutes on empty roads");
        }
        Trip trip = Trip.publish(command.tripId(), command.driverId(), route, command.departure(), command.seats());
        return transactions.inTransaction(() -> addUnlessRetry(trip, now));
    }

    /**
     * Insert-if-absent first, so two identical publishes racing each other can't both insert: the
     * second waits for the first to commit, writes nothing, and then compares.
     */
    private Result addUnlessRetry(Trip trip, Instant now) {
        if (trips.addIfAbsent(trip)) {
            return new Result(trip, true);
        }
        Trip existing = trips.findById(trip.id(), now).orElseThrow();
        if (!samePublish(existing, trip)) {
            throw new TripIdInUseException(trip.id());
        }
        return new Result(existing, false);
    }

    private static StopPolicy awayFromTheEnds(List<Vertex> route) {
        if (route.isEmpty()) {
            return StopPolicy.ANYWHERE; // Route.densify says what's wrong with it
        }
        return StopPolicy.awayFrom(List.of(route.getFirst().point(), route.getLast().point()), DOORSTEP_METERS);
    }

    private static boolean samePublish(Trip a, Trip b) {
        return a.driverId().equals(b.driverId())
                && a.departure().equals(b.departure())
                && a.seatCapacity() == b.seatCapacity()
                && a.route().points().equals(b.route().points());
    }
}
