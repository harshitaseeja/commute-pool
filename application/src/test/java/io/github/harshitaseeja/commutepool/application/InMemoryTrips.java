package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.matching.TrafficModel;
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
    Instant lastEarliest;
    Instant lastLatest;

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
        return Optional.ofNullable(stored.get(id)).map(t -> copy(t, t.bookings(), now));
    }

    @Override
    public Optional<Trip> lockById(TripId id, Instant now) {
        if (!transactions.inside) {
            throw new IllegalStateException("lockById outside a transaction protects nothing");
        }
        return findById(id, now);
    }

    @Override
    public List<Trip> couldBeDrivingBetween(Instant earliest, Instant latest, Instant now) {
        lastEarliest = earliest;
        lastLatest = latest;
        return stored.values().stream()
                .filter(t -> !t.departure().isAfter(latest))
                .filter(t -> !t.departure().plusSeconds(slowestDurationSeconds(t)).isBefore(earliest))
                .map(t -> copy(t, t.bookings(), now))
                .toList();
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

    private static long slowestDurationSeconds(Trip t) {
        return Math.round(t.route().freeFlowSeconds() * TrafficModel.MAX_FACTOR);
    }

    private static Trip copy(Trip t, List<Booking> bookings, Instant now) {
        List<Booking> copies = new ArrayList<>();
        for (Booking b : bookings) {
            copies.add(Booking.restore(b.id(), b.riderId(), b.interval(), b.seats(), b.status()));
        }
        return Trip.restore(t.id(), t.route(), t.departure(), t.seatCapacity(), copies, now);
    }
}
