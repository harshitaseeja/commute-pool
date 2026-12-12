package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A fake {@link Trips} for use-case tests that behaves like the database where it matters: it
 * stores <em>copies</em> (changing a loaded trip changes nothing stored until a write), booking ids
 * are unique across all trips, and {@link #lockById} insists on running inside a transaction.
 */
final class InMemoryTrips implements Trips {

    private final Map<TripId, Trip> stored = new LinkedHashMap<>();
    private final Set<BookingId> bookingIds = new HashSet<>();
    private final FakeTransactions transactions;
    int bookingWrites;
    TripFilter lastFilter;
    int loads;
    int findByIdCalls;

    InMemoryTrips(FakeTransactions transactions) {
        this.transactions = transactions;
    }

    @Override
    public boolean addIfAbsent(Trip trip) {
        if (stored.containsKey(trip.id())) {
            return false;
        }
        stored.put(trip.id(), copy(trip, trip.bookings(), Instant.MIN));
        trip.bookings().forEach(b -> bookingIds.add(b.id()));
        return true;
    }

    @Override
    public Optional<Trip> findById(TripId id, Instant now) {
        findByIdCalls++;
        return Optional.ofNullable(stored.get(id)).map(t -> copy(t, t.bookings(), now));
    }

    @Override
    public Optional<Trip> lockById(TripId id, Instant now) {
        if (!transactions.inside) {
            throw new IllegalStateException("lockById outside a transaction protects nothing");
        }
        return findById(id, now);
    }

    /**
     * Exactly the filter, read as "some route point lies in each area", with exact distances and
     * lengths: the database may return more, and looser bounds.
     */
    @Override
    public List<TripCandidate> candidates(TripFilter filter) {
        lastFilter = filter;
        return stored.values().stream()
                .filter(t -> !t.expectedDeparture().isAfter(filter.window().latest()))
                .filter(t -> !t.expectedDeparture().plusSeconds(slowestDurationSeconds(t)).isBefore(filter.window().earliest()))
                .filter(t -> passesThrough(t, filter.pickupArea()) && passesThrough(t, filter.dropArea()))
                .map(t -> new TripCandidate(t.id(), closestApproach(t, filter.pickupArea().centre()),
                        closestApproach(t, filter.dropArea().centre()), t.route().lengthMeters()))
                .toList();
    }

    @Override
    public List<Trip> findAll(List<TripId> ids, Instant now) {
        loads += ids.size();
        return ids.stream().map(stored::get).filter(Objects::nonNull).map(t -> copy(t, t.bookings(), now)).toList();
    }

    private static double closestApproach(Trip t, GeoPoint p) {
        return t.route().geometry().stream().mapToDouble(q -> Distance.meters(p, q)).min().orElseThrow();
    }

    @Override
    public void addBooking(TripId tripId, Booking booking) {
        if (!bookingIds.add(booking.id())) {
            throw new BookingIdInUseException(booking.id());
        }
        bookingWrites++;
        Trip trip = stored.get(tripId);
        List<Booking> bookings = new ArrayList<>(trip.bookings());
        bookings.add(booking);
        stored.put(tripId, copy(trip, bookings, Instant.MIN));
    }

    @Override
    public void markStarted(TripId tripId, Instant startedAt) {
        Trip trip = stored.get(tripId);
        stored.put(tripId, Trip.restore(new Trip.Stored(trip.id(), trip.driverId(), trip.route(), trip.departure(),
                trip.seatCapacity(), startedAt, copies(trip.bookings())), Instant.MIN));
    }

    @Override
    public void updateBooking(TripId tripId, Booking booking) {
        Trip trip = stored.get(tripId);
        List<Booking> bookings = trip.bookings().stream().map(b -> b.id().equals(booking.id()) ? booking : b).toList();
        stored.put(tripId, copy(trip, bookings, Instant.MIN));
        bookingWrites++;
    }

    @Override
    public Optional<BookingOnTrip> findBooking(TripId tripId, BookingId bookingId) {
        return findById(tripId, Instant.MIN).flatMap(t -> t.bookings().stream().filter(b -> b.id().equals(bookingId))
                .findFirst().map(b -> new BookingOnTrip(b, t.departure(), t.startedAt().orElse(null))));
    }

    @Override
    public int deleteDepartedBefore(Instant cutoff, int limit) {
        List<TripId> old = stored.values().stream().filter(t -> t.expectedDeparture().isBefore(cutoff)).limit(limit)
                .map(Trip::id).toList();
        old.forEach(stored::remove);
        return old.size();
    }

    @Override
    public void delete(TripId tripId) {
        stored.remove(tripId);
    }

    @Override
    public int activeBookings(RiderId rider, Instant after) {
        return (int) stored.values().stream().filter(t -> t.expectedDeparture().isAfter(after))
                .flatMap(t -> t.bookings().stream())
                .filter(b -> b.riderId().equals(rider) && b.status().holdsSeat()).count();
    }

    int riderLocks;

    @Override
    public void lockRider(RiderId rider) {
        if (!transactions.inside) {
            throw new IllegalStateException("lockRider outside a transaction protects nothing");
        }
        riderLocks++;
    }

    private static boolean passesThrough(Trip t, Circle area) {
        return t.route().geometry().stream().anyMatch(area::contains);
    }

    private static long slowestDurationSeconds(Trip t) {
        return Math.round(t.route().freeFlowSeconds() * TrafficModel.MAX_FACTOR);
    }

    private static Trip copy(Trip t, List<Booking> bookings, Instant now) {
        return Trip.restore(new Trip.Stored(t.id(), t.driverId(), t.route(), t.departure(), t.seatCapacity(),
                t.startedAt().orElse(null), copies(bookings)), now);
    }

    private static List<Booking> copies(List<Booking> bookings) {
        List<Booking> copies = new ArrayList<>();
        for (Booking b : bookings) {
            copies.add(Booking.restore(b.id(), b.riderId(), b.interval(), b.seats(), b.pin(), b.status(),
                    b.driverArrivedAt().orElse(null), b.pinFailures()));
        }
        return copies;
    }
}
