package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Something riders watching a trip should hear about. Fanned out to every server holding a
 * watcher of the trip (ADR-0010), so it carries nothing a rider may not see: a position inside a
 * privacy zone is dropped here, before fan-out, never filtered at the edge.
 */
public sealed interface LiveEvent {

    TripId tripId();

    /** The driver pressed Start. */
    record Started(TripId tripId, Instant startedAt) implements LiveEvent {
        public Started {
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(startedAt, "startedAt");
        }
    }

    /**
     * The car moved. {@code position} is null when it is inside a privacy zone: riders then get
     * only a coarse countdown, worked out from the progress index.
     */
    record Moved(TripId tripId, Instant at, int progressIndex, GeoPoint position) implements LiveEvent, CarProgress {
        public Moved {
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(at, "at");
            if (progressIndex < 0) {
                throw new IllegalArgumentException("progress index must be >= 0: " + progressIndex);
            }
        }

        /** The event for a fix: without its position if the fix is hidden. */
        public static Moved of(TripId tripId, PositionFix fix) {
            return new Moved(tripId, fix.at(), fix.progressIndex(), fix.hidden() ? null : fix.point());
        }

        public Optional<GeoPoint> shownPosition() {
            return Optional.ofNullable(position);
        }
    }

    /** A booking boarded or became a no-show. */
    record BookingChanged(TripId tripId, BookingId bookingId, BookingStatus status) implements LiveEvent {
        public BookingChanged {
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(bookingId, "bookingId");
            Objects.requireNonNull(status, "status");
        }
    }
}
