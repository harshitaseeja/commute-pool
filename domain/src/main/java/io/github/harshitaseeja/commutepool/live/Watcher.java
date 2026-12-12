package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.Objects;

/**
 * A rider watching the trip they booked: their stretch, their booking's status, and whether the
 * trip has started, which the watcher updates as events arrive. Until it has started there is no
 * live state to look up, so a waiting rider costs nothing (review of M2).
 */
public record Watcher(TripId tripId, BookingId bookingId, SeatInterval interval, BookingStatus status,
                      Instant departure, boolean started) {

    public Watcher {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(departure, "departure");
    }

    /** This watcher after {@code event}: a start or a move means started; only its own booking's changes matter. */
    public Watcher after(LiveEvent event) {
        return switch (event) {
            case LiveEvent.BookingChanged c when c.bookingId().equals(bookingId) -> withStatus(c.status());
            case LiveEvent.BookingChanged c -> this;
            case LiveEvent.Started s -> started ? this : new Watcher(tripId, bookingId, interval, status, departure, true);
            case LiveEvent.Moved m -> started ? this : new Watcher(tripId, bookingId, interval, status, departure, true);
        };
    }

    public Watcher withStatus(BookingStatus newStatus) {
        return newStatus == status ? this : new Watcher(tripId, bookingId, interval, newStatus, departure, started);
    }
}
