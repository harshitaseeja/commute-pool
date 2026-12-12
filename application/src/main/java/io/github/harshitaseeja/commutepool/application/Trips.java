package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.Booking;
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
}
