package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.rider.RiderId;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A rider's claim on {@code seats} seats of a trip over {@code interval}.
 *
 * <p>An entity: two bookings are the same booking when their ids match, whatever else differs.
 * Only its {@link Trip} creates or changes it, so the trip's seat and live-trip rules can't be
 * bypassed (ADR-0002, ADR-0010).
 */
public final class Booking {

    /** Wrong PINs allowed before boarding by PIN is locked (Uber allows 5; case study §6). */
    public static final int MAX_PIN_FAILURES = 5;

    /** What entering a PIN did. */
    public enum Boarding { BOARDED, ALREADY_BOARDED, WRONG_PIN }

    private final BookingId id;
    private final RiderId riderId;
    private final SeatInterval interval;
    private final int seats;
    private final TripPin pin;
    private BookingStatus status;
    private Instant driverArrivedAt;
    private int pinFailures;

    private Booking(BookingId id, RiderId riderId, SeatInterval interval, int seats, TripPin pin,
                    BookingStatus status, Instant driverArrivedAt, int pinFailures) {
        this.id = Objects.requireNonNull(id, "id");
        this.riderId = Objects.requireNonNull(riderId, "riderId");
        this.interval = Objects.requireNonNull(interval, "interval");
        this.pin = Objects.requireNonNull(pin, "pin");
        this.status = Objects.requireNonNull(status, "status");
        if (seats < 1 || seats > Trip.MAX_SEATS) {
            throw new IllegalArgumentException("seats must be 1.." + Trip.MAX_SEATS + ": " + seats);
        }
        this.seats = seats;
        this.driverArrivedAt = driverArrivedAt;
        if (pinFailures < 0) {
            throw new IllegalArgumentException("PIN failures must be >= 0: " + pinFailures);
        }
        this.pinFailures = pinFailures;
    }

    static Booking confirmed(BookingId id, RiderId riderId, SeatInterval interval, int seats, TripPin pin) {
        return new Booking(id, riderId, interval, seats, pin, BookingStatus.CONFIRMED, null, 0);
    }

    /**
     * Rebuilds a stored booking, e.g. in the persistence adapter. It only becomes part of a trip
     * through {@link Trip#restore}, which re-checks the trip's seat rule.
     *
     * @param driverArrivedAt when the driver said they were at the pickup, or null
     * @param pinFailures     wrong PINs entered so far
     */
    public static Booking restore(BookingId id, RiderId riderId, SeatInterval interval, int seats, TripPin pin,
                                  BookingStatus status, Instant driverArrivedAt, int pinFailures) {
        return new Booking(id, riderId, interval, seats, pin, status, driverArrivedAt, pinFailures);
    }

    /**
     * True if this booking holds its seats at {@code now}. v1 statuses don't depend on time; a
     * future {@code PENDING} status with a lease will, without changing any caller.
     */
    public boolean occupiesSeatAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return status.holdsSeat();
    }

    /** Same rider, stretch and seats: what a client retrying the same request would send. */
    boolean sameRequestAs(Booking other) {
        return riderId.equals(other.riderId) && interval.equals(other.interval) && seats == other.seats;
    }

    /** The first arrival counts: the grace period runs from it, and a second tap doesn't restart it. */
    void recordDriverArrival(Instant now) {
        requireStatus(BookingStatus.CONFIRMED, "the driver can only arrive for a rider who hasn't boarded");
        if (driverArrivedAt == null) {
            driverArrivedAt = Objects.requireNonNull(now, "now");
        }
    }

    /**
     * A wrong PIN is counted, not thrown, so the caller can store the count before refusing: a
     * rolled-back counter would let a driver guess all 10,000 PINs.
     */
    Boarding board(TripPin entered) {
        if (status == BookingStatus.BOARDED) {
            return Boarding.ALREADY_BOARDED;
        }
        requireStatus(BookingStatus.CONFIRMED, "only a confirmed booking can board");
        if (pinFailures >= MAX_PIN_FAILURES) {
            throw new TripRuleException("too many wrong PINs for booking " + id.value() + ": the rider confirms boarding instead");
        }
        if (!pin.equals(entered)) {
            pinFailures++;
            return Boarding.WRONG_PIN;
        }
        status = BookingStatus.BOARDED;
        return Boarding.BOARDED;
    }

    void markNoShow() {
        requireStatus(BookingStatus.CONFIRMED, "only a confirmed booking can become a no-show");
        status = BookingStatus.NO_SHOW;
    }

    private void requireStatus(BookingStatus expected, String message) {
        if (status != expected) {
            throw new TripRuleException(message + " (booking " + id.value() + " is " + status + ")");
        }
    }

    public BookingId id() {
        return id;
    }

    public RiderId riderId() {
        return riderId;
    }

    public SeatInterval interval() {
        return interval;
    }

    public int seats() {
        return seats;
    }

    public TripPin pin() {
        return pin;
    }

    public BookingStatus status() {
        return status;
    }

    public Optional<Instant> driverArrivedAt() {
        return Optional.ofNullable(driverArrivedAt);
    }

    public int pinFailures() {
        return pinFailures;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Booking other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Booking[" + id.value() + ", " + interval + ", seats=" + seats + ", " + status + "]";
    }
}
