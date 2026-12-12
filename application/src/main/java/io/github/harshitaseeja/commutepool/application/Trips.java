package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Port: where trips are kept. Named in domain words ("the trips"), not storage words.
 *
 * <p>Writes say exactly what changes (a new trip, a new booking) rather than "save this trip", so
 * an adapter never has to guess, and can report when a write didn't happen.
 *
 * <p>{@code now} is passed to every read because rebuilding a trip re-checks its seats at a moment
 * in time (a future booking lease may have expired).
 */
public interface Trips {

    /**
     * Stores a newly published trip with its bookings, unless a trip with its id already exists.
     *
     * @return true if stored; false if the id was taken (nothing was written)
     */
    boolean addIfAbsent(Trip trip);

    /** The trip, if it exists. No lock: for reading only. */
    Optional<Trip> findById(TripId id, Instant now);

    /**
     * The trip, locked against concurrent changes until the current transaction ends, with its
     * bookings read <em>after</em> the lock was taken. Must be called inside
     * {@link Transactions#inTransaction}; this is what makes booking safe (framing §7).
     *
     * @throws TripBusyException     if the lock can't be taken within a short wait
     * @throws IllegalStateException if called outside a transaction
     */
    Optional<Trip> lockById(TripId id, Instant now);

    /**
     * The trips {@code filter} describes, without loading them: each with how close its route
     * comes and how long it is. The route passes through both areas, and the car has left by the
     * end of the window and, even in the worst traffic a model may report, not yet finished at
     * the start of it. May include a few extra trips; never leaves one out (ADR-0007, ADR-0008).
     */
    List<TripCandidate> candidates(TripFilter filter);

    /**
     * These trips with their bookings, in any order. For reading only (no lock). A trip that no
     * longer exists, or that the store can't rebuild, is left out (and logged): one bad trip must
     * not break every search near it.
     */
    List<Trip> findAll(List<TripId> ids, Instant now);

    /**
     * Stores a booking just added to {@code tripId}'s aggregate.
     *
     * @throws BookingIdInUseException if a booking with that id already exists, on any trip
     */
    void addBooking(TripId tripId, Booking booking);

    /**
     * Records that the driver pressed Start: from now on search filters and ETAs use
     * {@code startedAt} as the expected departure (framing §8.1).
     */
    void markStarted(TripId tripId, Instant startedAt);

    /** Stores a booking's new status and driver arrival, after the trip changed them. */
    void updateBooking(TripId tripId, Booking booking);

    /**
     * One booking, when its trip departs (as published), and when it started (null if not yet):
     * all a rider's live view needs to open.
     */
    record BookingOnTrip(Booking booking, Instant departure, Instant startedAt) {
    }

    /**
     * One booking of a trip, without loading the trip: opening a rider's live stream must stay
     * cheap even when thousands reconnect at once (experiment 004).
     */
    Optional<BookingOnTrip> findBooking(TripId tripId, BookingId bookingId);

    /**
     * Deletes trips (and their bookings) expected to have departed before {@code cutoff}, at most
     * {@code limit} at a time: no history is kept past the retention period (framing §8.3, DPDP).
     *
     * @return how many were deleted
     */
    int deleteDepartedBefore(Instant cutoff, int limit);

    /** Deletes one trip and its bookings, e.g. a finished demo replay. */
    void delete(TripId tripId);

    /** Bookings this rider holds (not no-shows) on trips expected to depart after {@code after}. */
    int activeBookings(RiderId rider, Instant after);

    /**
     * Holds this rider against other transactions until the current one ends, so two bookings
     * racing past a per-rider limit can't both pass.
     */
    void lockRider(RiderId rider);
}
