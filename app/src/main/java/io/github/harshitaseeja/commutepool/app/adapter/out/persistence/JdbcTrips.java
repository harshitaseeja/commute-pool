package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.PublishTrip;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.TripCandidate;
import io.github.harshitaseeja.commutepool.application.TripFilter;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static io.github.harshitaseeja.commutepool.app.adapter.out.persistence.TripRows.toUtc;
import static java.util.Map.entry;

/**
 * {@link Trips} in Postgres with plain SQL (ADR-0005). A trip is one {@code trip} row plus its
 * {@code booking} rows; {@link TripRows} converts between rows and domain objects. Every write
 * checks that it wrote what it meant to. Search reads routes through a {@link RouteCache}.
 */
public final class JdbcTrips implements Trips {

    private static final Logger log = LoggerFactory.getLogger(JdbcTrips.class);

    /** A trip row's small columns, and its route (~13 KB, the expensive part to read). */
    private static final String HEADER_COLUMNS = "id, driver_id, departure, seat_capacity, started_at";
    private static final String ROUTE_COLUMNS = "point_lat, point_lon, point_offset_m, point_free_flow_s, point_stoppable";
    private static final String BOOKING_COLUMNS =
            "id, trip_id, rider_id, from_index, to_index, seats, pin, status, driver_arrived_at, pin_failures";

    /** Postgres SQLSTATE for "canceling statement due to lock timeout". */
    private static final String LOCK_NOT_AVAILABLE = "55P03";

    /** The longest any trip can take: the free-flow limit at the worst allowed traffic. */
    private static final long LONGEST_TRIP_SECONDS =
            Math.round(PublishTrip.MAX_FREE_FLOW.toSeconds() * TrafficModel.MAX_FACTOR);

    /**
     * Our distances are haversine on a sphere; PostGIS measures in UTM metres, whose scale at
     * Bengaluru is ~1.0006 and which differ from the sphere by well under 1%. Widening every radius
     * by 1% (plus a metre) keeps every trip the matcher could accept (ADR-0007); shrinking a
     * distance the same way makes it a safe lower bound (ADR-0008).
     */
    private static final double RADIUS_MARGIN = 1.01;

    /**
     * The trips a {@link TripFilter} describes, possibly a few more. In order: the expected
     * departure range (an index; the start time once the driver has started), the exact
     * end-of-trip test (a plain column), then the route corridor near the pickup and near the drop
     * (the GiST index, then the cheap exact distance on the simplified line, widened by its tolerance).
     */
    private static final String CANDIDATES = """
            expected_departure between :lowest and :latest
            and expected_departure + make_interval(secs => free_flow_seconds * :maxFactor) >= :earliest
            and ST_DWithin(corridor, %s, :pickupRadius + route_corridor_tolerance_m())
            and ST_DWithin(corridor, %s, :dropRadius + route_corridor_tolerance_m())"""
            .formatted(corridorPoint("pickup"), corridorPoint("drop"));

    private final JdbcClient jdbc;
    private final RouteCache routeCache;

    public JdbcTrips(JdbcClient jdbc, RouteCache routeCache) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.routeCache = Objects.requireNonNull(routeCache, "routeCache");
    }

    @Override
    public boolean addIfAbsent(Trip trip) {
        TripRows.RouteArrays route = TripRows.RouteArrays.of(trip.route());
        int inserted = jdbc.sql("insert into trip (" + HEADER_COLUMNS + ", " + ROUTE_COLUMNS + ")"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict (id) do nothing")
                .params(trip.id().value(), trip.driverId().value(), toUtc(trip.departure()), trip.seatCapacity(),
                        trip.startedAt().map(TripRows::toUtc).orElse(null),
                        route.lat(), route.lon(), route.offset(), route.freeFlow(), route.stoppable())
                .update();
        if (inserted == 0) {
            return false;
        }
        trip.bookings().forEach(b -> addBooking(trip.id(), b));
        return true;
    }

    @Override
    public Optional<Trip> findById(TripId id, Instant now) {
        return loadOne(id, "", now);
    }

    @Override
    public Optional<Trip> lockById(TripId id, Instant now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("lockById outside a transaction: the lock would end with the statement");
        }
        // Wait at most 2 s for another booking of the same trip; beyond that, fail fast and let the
        // client retry rather than pile up connections (industry review §5). SET LOCAL lasts until
        // the transaction ends.
        jdbc.sql("set local lock_timeout = '2s'").update();
        try {
            return loadOne(id, " for update", now);
        } catch (DataAccessException e) {
            // Checked by SQLSTATE: in our test Spring left Postgres's lock timeout uncategorised.
            if (e.getMostSpecificCause() instanceof SQLException sql && LOCK_NOT_AVAILABLE.equals(sql.getSQLState())) {
                throw new TripBusyException(id, e);
            }
            throw e;
        }
    }

    /** Ids, distance bounds and lengths only: no route arrays leave the database (ADR-0008). */
    @Override
    public List<TripCandidate> candidates(TripFilter filter) {
        String sql = "select id, " + routeAtLeast("pickup") + " as start_to_route, "
                + routeAtLeast("drop") + " as destination_to_route, route_meters from trip where " + CANDIDATES;
        return jdbc.sql(sql).params(candidateParams(filter))
                .query((rs, row) -> new TripCandidate(new TripId(rs.getObject("id", UUID.class)),
                        rs.getDouble("start_to_route"), rs.getDouble("destination_to_route"), rs.getDouble("route_meters")))
                .list();
    }

    /**
     * Each trip's small columns and bookings are read fresh; its route comes from the cache when
     * it can (ADR-0009), since routes never change.
     */
    @Override
    public List<Trip> findAll(List<TripId> ids, Instant now) {
        if (ids.isEmpty()) {
            return List.of();
        }
        UUID[] tripIds = ids.stream().map(TripId::value).toArray(UUID[]::new);
        List<TripRows.TripRow> rows = jdbc.sql("select " + HEADER_COLUMNS + " from trip where id = any(?)")
                .param(tripIds).query(TripRows::tripRow).list();
        Map<UUID, Route> routes = routesOf(tripIds);
        Map<UUID, List<Booking>> bookings = bookingsOf(tripIds);
        return rows.stream()
                .filter(row -> routes.containsKey(row.id()))
                .flatMap(row -> restoreOrSkip(row, routes.get(row.id()), bookings.getOrDefault(row.id(), List.of()), now)
                        .stream())
                .toList();
    }

    @Override
    public void addBooking(TripId tripId, Booking b) {
        int inserted = jdbc.sql("insert into booking (" + BOOKING_COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                        + " on conflict (id) do nothing")
                .params(b.id().value(), tripId.value(), b.riderId().value(), b.interval().fromIndex(),
                        b.interval().toIndex(), b.seats(), b.pin().digits(), b.status().name(),
                        b.driverArrivedAt().map(TripRows::toUtc).orElse(null), b.pinFailures())
                .update();
        if (inserted == 0) {
            throw new BookingIdInUseException(b.id());
        }
    }

    @Override
    public void markStarted(TripId tripId, Instant startedAt) {
        int updated = jdbc.sql("update trip set started_at = ? where id = ? and started_at is null")
                .params(toUtc(startedAt), tripId.value())
                .update();
        requireOneRow(updated, "start trip " + tripId.value());
    }

    @Override
    public void updateBooking(TripId tripId, Booking b) {
        int updated = jdbc.sql("update booking set status = ?, driver_arrived_at = ?, pin_failures = ?"
                        + " where id = ? and trip_id = ?")
                .params(b.status().name(), b.driverArrivedAt().map(TripRows::toUtc).orElse(null), b.pinFailures(),
                        b.id().value(), tripId.value())
                .update();
        requireOneRow(updated, "update booking " + b.id().value());
    }

    @Override
    public Optional<BookingOnTrip> findBooking(TripId tripId, BookingId bookingId) {
        return jdbc.sql("select b.id, b.trip_id, b.rider_id, b.from_index, b.to_index, b.seats, b.pin, b.status,"
                        + " b.driver_arrived_at, b.pin_failures, t.departure, t.started_at"
                        + " from booking b join trip t on t.id = b.trip_id"
                        + " where b.id = ? and b.trip_id = ?")
                .params(bookingId.value(), tripId.value())
                .query((rs, n) -> new BookingOnTrip(TripRows.bookingRow(rs, n).booking(),
                        rs.getObject("departure", OffsetDateTime.class).toInstant(), TripRows.nullableInstant(rs, "started_at")))
                .optional();
    }

    @Override
    public int deleteDepartedBefore(Instant cutoff, int limit) {
        return jdbc.sql("delete from trip where id in (select id from trip where expected_departure < ? limit ?)")
                .params(toUtc(cutoff), limit)
                .update();
    }

    @Override
    public void delete(TripId tripId) {
        jdbc.sql("delete from trip where id = ?").param(tripId.value()).update();
    }

    @Override
    public int activeBookings(RiderId rider, Instant after) {
        return jdbc.sql("""
                        select count(*) from booking b join trip t on t.id = b.trip_id
                        where b.rider_id = ? and b.status in ('CONFIRMED', 'BOARDED') and t.expected_departure > ?""")
                .params(rider.value(), toUtc(after))
                .query(Integer.class).single();
    }

    /** A transaction-scoped advisory lock on the rider's id (released at commit or rollback). */
    @Override
    public void lockRider(RiderId rider) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(?, 1))").param(rider.value().toString())
                .query((rs, n) -> 1).single();
    }

    /** A write that changed nothing means the caller's picture of the database was wrong: fail loudly. */
    private static void requireOneRow(int updated, String what) {
        if (updated != 1) {
            throw new IllegalStateException("expected to " + what + ", changed " + updated + " rows");
        }
    }

    private static Map<String, Object> candidateParams(TripFilter filter) {
        return Map.ofEntries(
                entry("lowest", toUtc(filter.window().earliest().minusSeconds(LONGEST_TRIP_SECONDS))),
                entry("earliest", toUtc(filter.window().earliest())),
                entry("latest", toUtc(filter.window().latest())),
                entry("maxFactor", TrafficModel.MAX_FACTOR),
                entry("pickupLon", filter.pickupArea().centre().lon()),
                entry("pickupLat", filter.pickupArea().centre().lat()),
                entry("pickupRadius", widened(filter.pickupArea().radiusMeters())),
                entry("dropLon", filter.dropArea().centre().lon()),
                entry("dropLat", filter.dropArea().centre().lat()),
                entry("dropRadius", widened(filter.dropArea().radiusMeters())),
                entry("margin", RADIUS_MARGIN));
    }

    private static double widened(double meters) {
        return meters * RADIUS_MARGIN + 1;
    }

    /**
     * SQL for a lower bound, in our metres, on the straight line from point {@code name} to the
     * nearest route point: every route point is within the tolerance of the corridor, so none is
     * nearer than the corridor less the tolerance; then the projection margin, as in {@link #widened}.
     */
    private static String routeAtLeast(String name) {
        return "greatest(0, (ST_Distance(corridor, %s) - route_corridor_tolerance_m()) / :margin - 1)"
                .formatted(corridorPoint(name));
    }

    /**
     * SQL for the point {@code :<name>Lon, :<name>Lat} in the corridor's coordinates, as a scalar
     * subquery: Postgres computes it once per query (an InitPlan), even in a generic prepared plan.
     */
    private static String corridorPoint(String name) {
        return "(select corridor_point(:%sLon, :%sLat))".formatted(name, name);
    }

    /** The bookings of all these trips in one query, grouped by trip, each list in booking order. */
    private Map<UUID, List<Booking>> bookingsOf(UUID[] tripIds) {
        if (tripIds.length == 0) {
            return Map.of();
        }
        return jdbc.sql("select " + BOOKING_COLUMNS + " from booking where trip_id = any(?) order by created_at, id")
                .param(tripIds)
                .query(TripRows::bookingRow).list().stream()
                .collect(Collectors.groupingBy(TripRows.BookingRow::tripId,
                        Collectors.mapping(TripRows.BookingRow::booking, Collectors.toList())));
    }

    /**
     * The routes of these trips: cached ones from memory, the rest in one query, then cached. A
     * route that breaks the route rules is logged and left out, never cached.
     */
    private Map<UUID, Route> routesOf(UUID[] tripIds) {
        Map<UUID, Route> routes = new HashMap<>();
        List<UUID> missing = new ArrayList<>();
        for (UUID id : tripIds) {
            routeCache.get(id).ifPresentOrElse(route -> routes.put(id, route), () -> missing.add(id));
        }
        if (!missing.isEmpty()) {
            jdbc.sql("select id, " + ROUTE_COLUMNS + " from trip where id = any(?)")
                    .param(missing.toArray(UUID[]::new))
                    .query(TripRows::routeRow).list()
                    .forEach(row -> routeOrSkip(row).ifPresent(route -> {
                        routeCache.put(row.tripId(), route);
                        routes.put(row.tripId(), route);
                    }));
        }
        return routes;
    }

    /** One corrupt trip shouldn't break every search that passes near it: log it and leave it out. */
    private static Optional<Trip> restoreOrSkip(TripRows.TripRow row, Route route, List<Booking> bookings, Instant now) {
        try {
            return Optional.of(row.toTrip(route, bookings, now));
        } catch (CorruptTripException e) {
            log.error("Skipping a corrupt trip in search", e);
            return Optional.empty();
        }
    }

    private static Optional<Route> routeOrSkip(TripRows.RouteRow row) {
        try {
            return Optional.of(row.toRoute());
        } catch (CorruptTripException e) {
            log.error("Skipping a trip with a corrupt route in search", e);
            return Optional.empty();
        }
    }

    /**
     * The trip row (locked if {@code lockClause} says so) with its route read from the row, then
     * its bookings, read after the lock. Never uses the route cache: booking reads exactly what is
     * stored.
     */
    private Optional<Trip> loadOne(TripId id, String lockClause, Instant now) {
        return jdbc.sql("select " + HEADER_COLUMNS + ", " + ROUTE_COLUMNS + " from trip where id = ?" + lockClause)
                .param(id.value())
                .query((rs, n) -> Map.entry(TripRows.tripRow(rs, n), TripRows.routeRow(rs, n)))
                .optional()
                .map(row -> row.getKey().toTrip(row.getValue().toRoute(), bookingsOf(id), now));
    }

    private List<Booking> bookingsOf(TripId id) {
        return jdbc.sql("select " + BOOKING_COLUMNS + " from booking where trip_id = ? order by created_at, id")
                .param(id.value())
                .query(TripRows::bookingRow)
                .list().stream()
                .map(TripRows.BookingRow::booking)
                .toList();
    }
}
