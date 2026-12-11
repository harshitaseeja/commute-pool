package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.PublishTrip;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static io.github.harshitaseeja.commutepool.app.adapter.out.persistence.TripRows.toUtc;

/**
 * {@link Trips} in Postgres with plain SQL (ADR-0005). A trip is one {@code trip} row plus its
 * {@code booking} rows; {@link TripRows} converts between rows and domain objects. Every write
 * checks that it wrote what it meant to.
 */
public final class JdbcTrips implements Trips {

    private static final Logger log = LoggerFactory.getLogger(JdbcTrips.class);

    private static final String TRIP_COLUMNS = """
            id, departure, seat_capacity, point_lat, point_lon, point_offset_m, point_free_flow_s, point_stoppable""";
    private static final String BOOKING_COLUMNS = "id, trip_id, rider_id, from_index, to_index, seats, status";

    /** Postgres SQLSTATE for "canceling statement due to lock timeout". */
    private static final String LOCK_NOT_AVAILABLE = "55P03";

    /** The longest any trip can take: the free-flow limit at the worst allowed traffic. */
    private static final long LONGEST_TRIP_SECONDS =
            Math.round(PublishTrip.MAX_FREE_FLOW.toSeconds() * TrafficModel.MAX_FACTOR);

    /**
     * Trips still on the road at :earliest (assuming the worst traffic) that have left by :latest.
     * The first condition lets the departure index narrow the scan; the second is the exact test.
     */
    private static final String COULD_BE_DRIVING = """
            departure between :lowest and :latest
            and departure + make_interval(secs => point_free_flow_s[cardinality(point_free_flow_s)] * :maxFactor)
                >= :earliest""";

    private final JdbcClient jdbc;

    public JdbcTrips(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    @Override
    public boolean addIfAbsent(Trip trip) {
        TripRows.RouteArrays route = TripRows.RouteArrays.of(trip.route());
        int inserted = jdbc.sql("insert into trip (" + TRIP_COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?)"
                        + " on conflict (id) do nothing")
                .params(trip.id().value(), toUtc(trip.departure()), trip.seatCapacity(),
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

    @Override
    public List<Trip> couldBeDrivingBetween(Instant earliest, Instant latest, Instant now) {
        Map<String, Object> window = Map.of(
                "lowest", toUtc(earliest.minusSeconds(LONGEST_TRIP_SECONDS)),
                "earliest", toUtc(earliest),
                "latest", toUtc(latest),
                "maxFactor", TrafficModel.MAX_FACTOR);
        List<TripRows.TripRow> rows = jdbc.sql("select " + TRIP_COLUMNS + " from trip where " + COULD_BE_DRIVING
                        + " order by departure")
                .params(window).query(TripRows::tripRow).list();
        Map<UUID, List<Booking>> bookings = jdbc.sql("select " + BOOKING_COLUMNS + " from booking"
                        + " where trip_id in (select id from trip where " + COULD_BE_DRIVING + ") order by created_at, id")
                .params(window).query(TripRows::bookingRow).list().stream()
                .collect(Collectors.groupingBy(TripRows.BookingRow::tripId,
                        Collectors.mapping(TripRows.BookingRow::booking, Collectors.toList())));
        return rows.stream()
                .flatMap(row -> restoreOrSkip(row, bookings.getOrDefault(row.id(), List.of()), now).stream())
                .toList();
    }

    @Override
    public void addBooking(TripId tripId, Booking b) {
        int inserted = jdbc.sql("""
                        insert into booking (id, trip_id, rider_id, from_index, to_index, seats, status)
                        values (?, ?, ?, ?, ?, ?, ?)
                        on conflict (id) do nothing""")
                .params(b.id().value(), tripId.value(), b.riderId().value(), b.interval().fromIndex(),
                        b.interval().toIndex(), b.seats(), b.status().name())
                .update();
        if (inserted == 0) {
            throw new BookingIdInUseException(b.id());
        }
    }

    /** One corrupt trip shouldn't break every search that passes near it: log it and leave it out. */
    private static Optional<Trip> restoreOrSkip(TripRows.TripRow row, List<Booking> bookings, Instant now) {
        try {
            return Optional.of(row.toTrip(bookings, now));
        } catch (CorruptTripException e) {
            log.error("Skipping a corrupt trip in search", e);
            return Optional.empty();
        }
    }

    /** The trip row (locked if {@code lockClause} says so), then its bookings, read after the lock. */
    private Optional<Trip> loadOne(TripId id, String lockClause, Instant now) {
        Optional<TripRows.TripRow> row = jdbc.sql("select " + TRIP_COLUMNS + " from trip where id = ?" + lockClause)
                .param(id.value())
                .query(TripRows::tripRow)
                .optional();
        return row.map(r -> r.toTrip(bookingsOf(id), now));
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
