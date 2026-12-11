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
     * Trips that could be somewhere on their route between {@code earliest} and {@code latest}:
     * departing no later than {@code latest}, and not yet finished at {@code earliest} even in the
     * worst traffic a model may report. The naive search scan (ADR-0003).
     */
    List<Trip> couldBeDrivingBetween(Instant earliest, Instant latest, Instant now);

    /**
     * Stores a booking just added to {@code tripId}'s aggregate.
     *
     * @throws BookingIdInUseException if a booking with that id already exists, on any trip
     */
    void addBooking(TripId tripId, Booking booking);
}
