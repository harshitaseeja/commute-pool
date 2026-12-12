package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.matching.DriverSchedule;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingNotFoundException;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;
import io.github.harshitaseeja.commutepool.trip.WrongPinException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Use cases at the pickup (framing §8.4): the driver says they've arrived, enters the rider's
 * PIN, or marks a no-show. Each locks the trip like a booking does, lets the {@link Trip} apply
 * its rule, stores the booking, and tells the rider's watchers.
 *
 * <p>"At the pickup" is judged from the driver's latest reported position, not from anything the
 * request claims.
 */
public final class RiderBoarding {

    /** A step that changes one booking of a locked trip, and what it reports back. */
    @FunctionalInterface
    private interface Step<R> {
        R apply(Trip trip, BookingId booking, Instant now);
    }

    /** A step's booking after it ran, and its result. */
    private record Changed<R>(Booking booking, R result) {
    }

    /** The driver's latest fix must be this fresh to prove where they are (review of M2). */
    public static final Duration FRESH_FIX = Duration.ofSeconds(60);

    private final Trips trips;
    private final Transactions transactions;
    private final LivePositions positions;
    private final LiveFeed feed;
    private final TrafficModel traffic;
    private final Clock clock;

    public RiderBoarding(Trips trips, Transactions transactions, LivePositions positions, LiveFeed feed,
                         TrafficModel traffic, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.feed = Objects.requireNonNull(feed, "feed");
        this.traffic = Objects.requireNonNull(traffic, "traffic");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The driver is at the rider's pickup; the grace period starts. */
    public Booking arrived(TripId tripId, BookingId bookingId, DriverId driver) {
        return change(tripId, bookingId, driver, (trip, b, now) -> {
            trip.driverArrived(b, driver, driverAt(tripId, now), now);
            return null;
        }).booking();
    }

    /**
     * The driver enters the PIN the rider told them. A wrong PIN is stored as a failure before it
     * is refused, so retries can't guess their way past the lockout.
     *
     * @throws WrongPinException if the PIN isn't the rider's
     */
    public Booking board(TripId tripId, BookingId bookingId, DriverId driver, TripPin pin) {
        Changed<Booking.Boarding> changed = change(tripId, bookingId, driver, (trip, b, now) -> trip.board(b, driver, pin));
        if (changed.result() == Booking.Boarding.WRONG_PIN) {
            throw new WrongPinException(bookingId);
        }
        return changed.booking();
    }

    /** The rider didn't turn up within the grace period. */
    public Booking noShow(TripId tripId, BookingId bookingId, DriverId driver) {
        return change(tripId, bookingId, driver, (trip, b, now) -> {
            trip.markNoShow(b, driver, driverAt(tripId, now), scheduledPickup(trip, b), now);
            return null;
        }).booking();
    }

    /**
     * Locks the trip, checks the driver before anything else (a stranger gets 403, never a hint
     * about the trip's state), applies the step, stores the booking, and tells watchers after the
     * commit if its status changed.
     */
    private <R> Changed<R> change(TripId tripId, BookingId bookingId, DriverId driver, Step<R> step) {
        record Outcome<T>(Changed<T> changed, BookingStatus before) {
        }
        Outcome<R> outcome = transactions.inTransaction(() -> {
            Instant now = clock.instant();
            Trip trip = trips.lockById(tripId, now).orElseThrow(() -> new TripNotFoundException(tripId));
            trip.requireDriver(driver);
            BookingStatus before = find(trip, bookingId).status();
            R result = step.apply(trip, bookingId, now);
            Booking booking = find(trip, bookingId);
            trips.updateBooking(tripId, booking);
            return new Outcome<>(new Changed<>(booking, result), before);
        });
        Booking booking = outcome.changed().booking();
        if (booking.status() != outcome.before()) {
            feed.publish(new LiveEvent.BookingChanged(tripId, bookingId, booking.status()));
        }
        return outcome.changed();
    }

    /** The pickup time the rider was shown when booking: from the published departure, not the start. */
    private Instant scheduledPickup(Trip trip, BookingId bookingId) {
        int pickup = find(trip, bookingId).interval().fromIndex();
        return DriverSchedule.published(trip, traffic).etaAt(trip.route().point(pickup));
    }

    /** Where the driver is, from a fix at most {@link #FRESH_FIX} old. */
    private GeoPoint driverAt(TripId tripId, Instant now) {
        PositionFix fix = positions.latest(tripId)
                .orElseThrow(() -> new TripRuleException("no position from the driver of trip " + tripId.value() + " yet"));
        if (fix.at().isBefore(now.minus(FRESH_FIX))) {
            throw new TripRuleException("the driver's last position is older than " + FRESH_FIX.toSeconds() + " s");
        }
        return fix.point();
    }

    private static Booking find(Trip trip, BookingId bookingId) {
        return trip.booking(bookingId).orElseThrow(() -> new BookingNotFoundException(trip.id(), bookingId));
    }
}
