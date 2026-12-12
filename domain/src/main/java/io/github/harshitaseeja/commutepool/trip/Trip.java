package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.rider.RiderId;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A driver's published journey, and the aggregate that owns its bookings (ADR-0002).
 *
 * <p>Every change to who sits where goes through this class, so the seat rule can't be skipped:
 * the booking transaction locks the trip row, loads the trip with its bookings, calls
 * {@link #book}, and saves. Capacity is fixed once published (framing §7).
 *
 * <p>The live-trip actions (start, driver arrived, board, no-show) are here too, for the same
 * reason: each is a rule about this trip's state, checked under its row lock (ADR-0010).
 */
public final class Trip {

    public static final int MAX_SEATS = 6;

    /** A driver may start this long before the published departure… */
    public static final Duration EARLIEST_START = Duration.ofMinutes(15);
    /** …and up to this long after it. Search relies on it to widen its departure filter. */
    public static final Duration LATEST_START = Duration.ofMinutes(30);
    /** The driver counts as "at the pickup" within this straight-line distance of it (ADR-0010). */
    public static final double AT_PICKUP_METERS = 150;
    /** How long the driver waits after arriving before a rider may be marked no-show (framing §8.4). */
    public static final Duration NO_SHOW_GRACE = Duration.ofMinutes(3);

    /** What a trip was stored as: the persistence adapter's way to rebuild one. */
    public record Stored(TripId id, DriverId driverId, Route route, Instant departure, int seatCapacity,
                         Instant startedAt, Collection<Booking> bookings) {
        public Stored {
            Objects.requireNonNull(bookings, "bookings");
        }
    }

    private final TripId id;
    private final DriverId driverId;
    private final Route route;
    private final Instant departure;
    private final int seatCapacity;
    private final List<Booking> bookings = new ArrayList<>();
    private Instant startedAt;

    private Trip(TripId id, DriverId driverId, Route route, Instant departure, int seatCapacity) {
        this.id = Objects.requireNonNull(id, "id");
        this.driverId = Objects.requireNonNull(driverId, "driverId");
        this.route = Objects.requireNonNull(route, "route");
        this.departure = Objects.requireNonNull(departure, "departure");
        if (seatCapacity < 1 || seatCapacity > MAX_SEATS) {
            throw new IllegalArgumentException("seat capacity must be 1.." + MAX_SEATS + ": " + seatCapacity);
        }
        this.seatCapacity = seatCapacity;
    }

    /** A newly published trip with no bookings. */
    public static Trip publish(TripId id, DriverId driverId, Route route, Instant departure, int seatCapacity) {
        return new Trip(id, driverId, route, departure, seatCapacity);
    }

    /**
     * Rebuilds a stored trip, e.g. in the persistence adapter. The stored bookings are checked
     * against the route and the capacity in one pass, so corrupt data fails loudly instead of
     * overselling.
     */
    public static Trip restore(Stored stored, Instant now) {
        Trip trip = new Trip(stored.id(), stored.driverId(), stored.route(), stored.departure(), stored.seatCapacity());
        trip.startedAt = stored.startedAt();
        for (Booking b : stored.bookings()) {
            trip.requireOnRoute(b.interval());
            if (trip.findById(b.id()).isPresent()) {
                throw new IllegalArgumentException("duplicate booking id: " + b.id().value());
            }
            trip.bookings.add(b);
        }
        if (!trip.seatMap(now).withinCapacity()) {
            throw new IllegalStateException("stored bookings exceed the capacity of trip " + trip.id.value());
        }
        if (trip.someRiderHasTwoActiveBookings(now)) {
            throw new IllegalStateException("a rider has two active bookings on trip " + trip.id.value());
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
    public Booking book(BookingId id, RiderId rider, SeatInterval interval, int seats, TripPin pin, Instant now) {
        Booking booking = Booking.confirmed(id, rider, interval, seats, pin);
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
     * The driver presses Start: from now on ETAs count from {@code now} instead of the published
     * departure (framing §8.1), and booked riders can see the car (framing §8.3).
     *
     * @return true if this call started the trip; false if it had already started (a retry)
     * @throws NotTheDriverException if {@code by} doesn't drive this trip
     * @throws TripRuleException     outside [departure − {@link #EARLIEST_START}, departure + {@link #LATEST_START}]
     */
    public boolean start(DriverId by, Instant now) {
        requireDriver(by);
        if (startedAt != null) {
            return false;
        }
        if (now.isBefore(departure.minus(EARLIEST_START)) || now.isAfter(departure.plus(LATEST_START))) {
            throw new TripRuleException("trip " + id.value() + " can only start from " + EARLIEST_START.toMinutes()
                    + " min before to " + LATEST_START.toMinutes() + " min after its departure, " + departure);
        }
        startedAt = Objects.requireNonNull(now, "now");
        return true;
    }

    /**
     * The driver says they are at the rider's pickup; the no-show grace period starts.
     *
     * @param driverAt the driver's latest reported position: must be at the pickup
     */
    public void driverArrived(BookingId bookingId, DriverId by, GeoPoint driverAt, Instant now) {
        Booking booking = liveBooking(bookingId, by);
        requireAtPickup(booking, driverAt);
        booking.recordDriverArrival(now);
    }

    /**
     * The driver enters the PIN the rider told them: proof the rider got in (framing §8.4). A
     * wrong PIN is counted on the booking (store it!) and reported, not thrown; after
     * {@link Booking#MAX_PIN_FAILURES} the booking can't be boarded by PIN any more.
     *
     * @throws TripRuleException if the booking isn't confirmed, or its PIN is locked
     */
    public Booking.Boarding board(BookingId bookingId, DriverId by, TripPin entered) {
        return liveBooking(bookingId, by).board(entered);
    }

    /**
     * The driver marks a rider who didn't turn up; their seats are free again. Only after the
     * driver arrived at the pickup and waited {@link #NO_SHOW_GRACE}, while still there, and never
     * after the rider boarded (framing §8.4). The wait runs from the arrival or the scheduled
     * pickup time, whichever is later: a driver who turns up early can't no-show a rider who is
     * on time (Uber's rule; case study live-location-practices §5).
     *
     * @param driverAt        the driver's latest reported position: must still be at the pickup
     * @param scheduledPickup when the rider was told the car would be there: from the published
     *                        departure, never the start (a driver who starts early must still wait)
     */
    public void markNoShow(BookingId bookingId, DriverId by, GeoPoint driverAt, Instant scheduledPickup, Instant now) {
        Booking booking = liveBooking(bookingId, by);
        Instant arrived = booking.driverArrivedAt()
                .orElseThrow(() -> new TripRuleException("the driver hasn't arrived at the pickup of booking " + bookingId.value()));
        Instant waitFrom = arrived.isAfter(scheduledPickup) ? arrived : scheduledPickup;
        if (now.isBefore(waitFrom.plus(NO_SHOW_GRACE))) {
            throw new TripRuleException("the rider has until " + waitFrom.plus(NO_SHOW_GRACE) + " to turn up");
        }
        requireAtPickup(booking, driverAt);
        booking.markNoShow();
    }

    /**
     * When the trip is expected to leave: the moment the driver pressed Start, or the published
     * departure until then. Every ETA counts from this.
     */
    public Instant expectedDeparture() {
        return startedAt != null ? startedAt : departure;
    }

    private Booking liveBooking(BookingId bookingId, DriverId by) {
        requireDriver(by);
        if (startedAt == null) {
            throw new TripRuleException("trip " + id.value() + " hasn't started");
        }
        return findById(bookingId)
                .orElseThrow(() -> new BookingNotFoundException(id, bookingId));
    }

    private void requireAtPickup(Booking booking, GeoPoint driverAt) {
        GeoPoint pickup = route.position(booking.interval().fromIndex());
        double meters = Distance.meters(pickup, Objects.requireNonNull(driverAt, "driverAt"));
        if (meters > AT_PICKUP_METERS) {
            throw new TripRuleException("the driver is " + Math.round(meters) + " m from the pickup, more than "
                    + Math.round(AT_PICKUP_METERS) + " m");
        }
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

    /** The booking with this id, if this trip has it. */
    public Optional<Booking> booking(BookingId bookingId) {
        return findById(bookingId);
    }

    /** Refuses anyone but this trip's driver. */
    public void requireDriver(DriverId by) {
        if (!driverId.equals(by)) {
            throw new NotTheDriverException(id, by);
        }
    }

    private Optional<Booking> findById(BookingId bookingId) {
        return bookings.stream().filter(b -> b.id().equals(bookingId)).findFirst();
    }

    public TripId id() {
        return id;
    }

    public DriverId driverId() {
        return driverId;
    }

    /** When the driver pressed Start, if they have. */
    public Optional<Instant> startedAt() {
        return Optional.ofNullable(startedAt);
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
