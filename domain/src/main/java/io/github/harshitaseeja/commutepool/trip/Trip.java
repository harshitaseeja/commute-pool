package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.rider.RiderId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A driver's published journey, and the aggregate that owns its bookings (ADR-0002).
 *
 * <p>Every change to who sits where goes through this class, so the seat rule can't be skipped:
 * the booking transaction locks the trip row, loads the trip with its bookings, calls
 * {@link #book}, and saves. Capacity is fixed once published (framing §7).
 */
public final class Trip {

    public static final int MAX_SEATS = 6;

    private final TripId id;
    private final Route route;
    private final Instant departure;
    private final int seatCapacity;
    private final List<Booking> bookings = new ArrayList<>();

    private Trip(TripId id, Route route, Instant departure, int seatCapacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.route = Objects.requireNonNull(route, "route");
        this.departure = Objects.requireNonNull(departure, "departure");
        if (seatCapacity < 1 || seatCapacity > MAX_SEATS) {
            throw new IllegalArgumentException("seat capacity must be 1.." + MAX_SEATS + ": " + seatCapacity);
        }
        this.seatCapacity = seatCapacity;
    }

    /** A newly published trip with no bookings. */
    public static Trip publish(TripId id, Route route, Instant departure, int seatCapacity) {
        return new Trip(id, route, departure, seatCapacity);
    }

    /**
     * Rebuilds a stored trip, e.g. in the persistence adapter. The stored bookings are checked
     * against the route and the capacity in one pass, so corrupt data fails loudly instead of
     * overselling.
     */
    public static Trip restore(TripId id, Route route, Instant departure, int seatCapacity,
                               Collection<Booking> bookings, Instant now) {
        Trip trip = new Trip(id, route, departure, seatCapacity);
        for (Booking b : bookings) {
            trip.requireOnRoute(b.interval());
            if (trip.findById(b.id()).isPresent()) {
                throw new IllegalArgumentException("duplicate booking id: " + b.id().value());
            }
            trip.bookings.add(b);
        }
        if (!trip.seatMap(now).withinCapacity()) {
            throw new IllegalStateException("stored bookings exceed the capacity of trip " + id.value());
        }
        if (trip.someRiderHasTwoActiveBookings(now)) {
            throw new IllegalStateException("a rider has two active bookings on trip " + id.value());
        }
        return trip;
    }

    /**
     * Books {@code seats} seats over {@code interval} for {@code rider}.
     *
     * <p>The caller chooses the booking id, which makes booking <em>idempotent</em>: a client
     * retrying after a timeout sends the same id and request and gets the existing booking back,
     * not a second one. It also keeps seeded demos reproducible.
     *
     * @throws NoSeatsLeftException        if the busiest point of the stretch has too few free seats
     * @throws RiderAlreadyBookedException if the rider already holds seats on this trip
     * @throws IllegalArgumentException    if the stretch isn't on this route, ends where a car can't
     *                                     stop, or the id is already used for a different request
     */
    public Booking book(BookingId id, RiderId rider, SeatInterval interval, int seats, Instant now) {
        Booking booking = Booking.confirmed(id, rider, interval, seats);
        Optional<Booking> existing = findById(id);
        if (existing.isPresent()) {
            return sameRequestOrThrow(existing.get(), booking);
        }
        if (hasActiveBooking(rider, now)) {
            throw new RiderAlreadyBookedException(this.id, rider);
        }
        requireOnRoute(interval);
        if (!seatMap(now).fits(interval, seats)) {
            throw new NoSeatsLeftException(this.id, interval, seats);
        }
        bookings.add(booking);
        return booking;
    }

    /**
     * The driver marks a rider who didn't turn up; their seats are free again from now on. Not
     * before the trip has started, so a driver can't free (and resell) a seat in advance. The
     * finer rule (GPS at the pickup, grace period over) belongs to the live-trip feature.
     */
    public void markNoShow(BookingId bookingId, Instant now) {
        if (now.isBefore(departure)) {
            throw new IllegalStateException("a rider can't be a no-show before the trip departs");
        }
        findById(bookingId)
                .orElseThrow(() -> new NoSuchElementException("no booking " + bookingId.value() + " on trip " + id.value()))
                .markNoShow();
    }

    /** Seats taken at every point of the route at {@code now}. */
    public SeatMap seatMap(Instant now) {
        return SeatMap.of(bookings, route.points().size(), seatCapacity, now);
    }

    private static Booking sameRequestOrThrow(Booking existing, Booking retry) {
        if (!existing.sameRequestAs(retry)) {
            throw new IllegalArgumentException("booking id " + existing.id().value() + " is already used for a different request");
        }
        return existing;
    }

    private void requireOnRoute(SeatInterval interval) {
        if (!route.canServe(interval)) {
            throw new IllegalArgumentException("stretch is not on this route or ends where a car can't stop: " + interval);
        }
    }

    /** True if {@code rider} holds seats on this trip at {@code now}; a no-show doesn't count. */
    private boolean hasActiveBooking(RiderId rider, Instant now) {
        return bookings.stream().anyMatch(b -> b.riderId().equals(rider) && b.occupiesSeatAt(now));
    }

    private boolean someRiderHasTwoActiveBookings(Instant now) {
        List<RiderId> active = bookings.stream().filter(b -> b.occupiesSeatAt(now)).map(Booking::riderId).toList();
        return active.size() != Set.copyOf(active).size();
    }

    private Optional<Booking> findById(BookingId bookingId) {
        return bookings.stream().filter(b -> b.id().equals(bookingId)).findFirst();
    }

    public TripId id() {
        return id;
    }

    public Route route() {
        return route;
    }

    public Instant departure() {
        return departure;
    }

    public int seatCapacity() {
        return seatCapacity;
    }

    /** All bookings, in the order they were made: a copy, unaffected by later bookings. */
    public List<Booking> bookings() {
        return List.copyOf(bookings);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Trip other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Trip[" + id.value() + ", departs " + departure + ", " + seatCapacity + " seats, "
                + bookings.size() + " bookings]";
    }
}
