package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.matching.DriverSchedule;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Use case: a rider books seats on a stretch of a trip, instantly (framing §7).
 *
 * <p>Search results may be stale, so this never trusts them: inside one transaction it locks the
 * trip, re-reads its bookings, checks the driver hasn't passed the pickup, and books.
 */
public final class BookSeat {

    /** What the rider sends. The booking id is chosen by the client, so retries are safe. */
    public record Command(TripId tripId, BookingId bookingId, RiderId riderId, SeatInterval interval, int seats) {
        public Command {
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(bookingId, "bookingId");
            Objects.requireNonNull(riderId, "riderId");
            Objects.requireNonNull(interval, "interval");
        }
    }

    /** The booking, and whether this call created it (false for a retry of the same booking). */
    public record Result(Booking booking, boolean created) {
    }

    private final Trips trips;
    private final Transactions transactions;
    private final TrafficModel traffic;
    private final RandomGenerator pins;
    private final BookingLimit limit;
    private final Clock clock;

    /**
     * @param pins  makes trip PINs: a secure generator in production, so PINs can't be guessed
     * @param limit bookings one rider may hold at once ({@link BookingLimit#NONE} for no limit)
     */
    public BookSeat(Trips trips, Transactions transactions, TrafficModel traffic, RandomGenerator pins,
                    BookingLimit limit, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.traffic = Objects.requireNonNull(traffic, "traffic");
        this.pins = Objects.requireNonNull(pins, "pins");
        this.limit = Objects.requireNonNull(limit, "limit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @throws TripNotFoundException                                         if there is no such trip
     * @throws PickupPassedException                                         if the driver is already past the pickup
     * @throws io.github.harshitaseeja.commutepool.trip.NoSeatsLeftException if the stretch is full
     * @throws BookingIdInUseException                                       if the id belongs to another booking
     * @throws TripBusyException                                             if the trip stayed locked too long
     * @throws BookingLimitReachedException                                  if the rider is at their limit
     */
    public Result book(Command command) {
        return transactions.inTransaction(() -> {
            Instant now = clock.instant();
            // Lock first, then read the bookings: two riders for the last seat now take turns.
            // Without the lock both read "1 seat free" and both insert (measured: 2-6 bookings
            // for 1 seat in 10 of 10 runs; docs/experiments/001-last-seat-race.md).
            Trip trip = trips.lockById(command.tripId(), now)
                    .orElseThrow(() -> new TripNotFoundException(command.tripId()));
            Optional<Booking> earlier = trip.booking(command.bookingId());
            if (earlier.isPresent()) {
                // a retry: same booking (its PIN unchanged), or refused if different
                return new Result(book(trip, command, earlier.get().pin(), now), false);
            }
            rejectIfPickupPassed(trip, command.interval(), now);
            rejectIfOverLimit(command.riderId(), now);
            Booking booking = book(trip, command, TripPin.random(pins), now);
            trips.addBooking(trip.id(), booking);
            return new Result(booking, true);
        });
    }

    private static Booking book(Trip trip, Command command, TripPin pin, Instant now) {
        return trip.book(command.bookingId(), command.riderId(), command.interval(), command.seats(), pin, now);
    }

    /**
     * The demo's per-visitor cap. Checked under a lock on the rider, so two bookings on different
     * trips (different trip locks) can't both slip under it. Counts trips not yet long gone.
     */
    private void rejectIfOverLimit(RiderId rider, Instant now) {
        if (!limit.limited()) {
            return;
        }
        trips.lockRider(rider);
        if (trips.activeBookings(rider, now.minus(Trip.LATEST_START)) >= limit.maxActivePerRider()) {
            throw new BookingLimitReachedException(rider, limit.maxActivePerRider());
        }
    }

    /** Same ETA as search (departure + free-flow × traffic), so what search offers, booking accepts. */
    private void rejectIfPickupPassed(Trip trip, SeatInterval interval, Instant now) {
        if (interval.fromIndex() > trip.route().lastIndex()) {
            return; // not on this route at all: Trip.book says so
        }
        Instant eta = DriverSchedule.of(trip, traffic).etaAt(trip.route().point(interval.fromIndex()));
        if (eta.isBefore(now)) {
            throw new PickupPassedException(trip.id(), interval.fromIndex());
        }
    }
}
