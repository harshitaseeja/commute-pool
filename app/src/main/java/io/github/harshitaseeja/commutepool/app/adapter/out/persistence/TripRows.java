package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Converts between database rows and domain objects. The domain never sees a {@link ResultSet};
 * SQL never sees a domain class (ADR-0005).
 */
final class TripRows {

    private TripRows() {
    }

    /**
     * The {@code trip} row as stored, without its route, before it is checked and its bookings
     * attached. Rebuilding is kept out of the row mapper so one corrupt trip can be skipped without
     * failing the whole query.
     */
    record TripRow(UUID id, UUID driverId, Instant departure, int seatCapacity, Instant startedAt) {
        /**
         * @throws CorruptTripException if the stored data breaks a domain rule
         */
        Trip toTrip(Route route, Collection<Booking> bookings, Instant now) {
            try {
                return Trip.restore(new Trip.Stored(new TripId(id), new DriverId(driverId), route, departure,
                        seatCapacity, startedAt, bookings), now);
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new CorruptTripException(id, e);
            }
        }
    }

    /** A trip's route as stored: its id and the five arrays. */
    record RouteRow(UUID tripId, RouteArrays arrays) {
        /**
         * @throws CorruptTripException if the stored points break a route rule
         */
        Route toRoute() {
            try {
                return arrays.toRoute();
            } catch (IllegalArgumentException e) {
                throw new CorruptTripException(tripId, e);
            }
        }
    }

    /** A {@code booking} row and the trip it belongs to. */
    record BookingRow(UUID tripId, Booking booking) {
    }

    /** A route as the five arrays stored on the trip row. */
    record RouteArrays(double[] lat, double[] lon, double[] offset, double[] freeFlow, boolean[] stoppable) {
        static RouteArrays of(Route route) {
            List<RoutePoint> points = route.points();
            int n = points.size();
            RouteArrays a = new RouteArrays(new double[n], new double[n], new double[n], new double[n], new boolean[n]);
            for (int i = 0; i < n; i++) {
                RoutePoint p = points.get(i);
                a.lat[i] = p.point().lat();
                a.lon[i] = p.point().lon();
                a.offset[i] = p.offsetMeters();
                a.freeFlow[i] = p.freeFlowSeconds();
                a.stoppable[i] = p.stoppable();
            }
            return a;
        }

        Route toRoute() {
            return Route.restore(lat, lon, offset, freeFlow, stoppable);
        }
    }

    /** Reads {@code id, driver_id, departure, seat_capacity, started_at}. */
    static TripRow tripRow(ResultSet rs, int rowNum) throws SQLException {
        return new TripRow(rs.getObject("id", UUID.class), rs.getObject("driver_id", UUID.class),
                instant(rs, "departure"), rs.getInt("seat_capacity"), nullableInstant(rs, "started_at"));
    }

    /** Reads {@code id} and the five {@code point_*} arrays. */
    static RouteRow routeRow(ResultSet rs, int rowNum) throws SQLException {
        RouteArrays arrays = new RouteArrays(doubles(rs.getArray("point_lat")), doubles(rs.getArray("point_lon")),
                doubles(rs.getArray("point_offset_m")), doubles(rs.getArray("point_free_flow_s")),
                booleans(rs.getArray("point_stoppable")));
        return new RouteRow(rs.getObject("id", UUID.class), arrays);
    }

    static BookingRow bookingRow(ResultSet rs, int rowNum) throws SQLException {
        Booking booking = Booking.restore(new BookingId(rs.getObject("id", UUID.class)),
                new RiderId(rs.getObject("rider_id", UUID.class)),
                new SeatInterval(rs.getInt("from_index"), rs.getInt("to_index")), rs.getInt("seats"),
                new TripPin(rs.getString("pin")), BookingStatus.valueOf(rs.getString("status")),
                nullableInstant(rs, "driver_arrived_at"), rs.getInt("pin_failures"));
        return new BookingRow(rs.getObject("trip_id", UUID.class), booking);
    }

    /** The Postgres driver speaks {@link OffsetDateTime} for {@code timestamptz}, not {@link Instant}. */
    static OffsetDateTime toUtc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static double[] doubles(Array array) throws SQLException {
        Object[] boxed = (Object[]) array.getArray();
        double[] out = new double[boxed.length];
        for (int i = 0; i < boxed.length; i++) {
            out[i] = ((Number) boxed[i]).doubleValue();
        }
        return out;
    }

    private static boolean[] booleans(Array array) throws SQLException {
        Object[] boxed = (Object[]) array.getArray();
        boolean[] out = new boolean[boxed.length];
        for (int i = 0; i < boxed.length; i++) {
            out[i] = (Boolean) boxed[i];
        }
        return out;
    }
}
