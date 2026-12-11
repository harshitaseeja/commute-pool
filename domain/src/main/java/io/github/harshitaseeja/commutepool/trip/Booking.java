package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.rider.RiderId;

import java.time.Instant;
import java.util.Objects;

/**
 * A rider's claim on {@code seats} seats of a trip over {@code interval}.
 *
 * <p>An entity: two bookings are the same booking when their ids match, whatever else differs.
 * Only its {@link Trip} creates or changes it, so the trip's seat rule can't be bypassed (ADR-0002).
 */
public final class Booking {

    private final BookingId id;
    private final RiderId riderId;
    private final SeatInterval interval;
    private final int seats;
    private BookingStatus status;

    private Booking(BookingId id, RiderId riderId, SeatInterval interval, int seats, BookingStatus status) {
        this.id = Objects.requireNonNull(id, "id");
        this.riderId = Objects.requireNonNull(riderId, "riderId");
        this.interval = Objects.requireNonNull(interval, "interval");
        this.status = Objects.requireNonNull(status, "status");
        if (seats < 1 || seats > Trip.MAX_SEATS) {
            throw new IllegalArgumentException("seats must be 1.." + Trip.MAX_SEATS + ": " + seats);
        }
        this.seats = seats;
    }

    static Booking confirmed(BookingId id, RiderId riderId, SeatInterval interval, int seats) {
        return new Booking(id, riderId, interval, seats, BookingStatus.CONFIRMED);
    }

    /**
     * Rebuilds a stored booking, e.g. in the persistence adapter. It only becomes part of a trip
     * through {@link Trip#restore}, which re-checks the trip's seat rule.
     */
    public static Booking restore(BookingId id, RiderId riderId, SeatInterval interval, int seats,
                                  BookingStatus status) {
        return new Booking(id, riderId, interval, seats, status);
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

    void markNoShow() {
        if (status != BookingStatus.CONFIRMED) {
            throw new IllegalStateException("only a confirmed booking can become a no-show: " + status);
        }
        status = BookingStatus.NO_SHOW;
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

    public BookingStatus status() {
        return status;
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
