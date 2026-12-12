package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.LiveTrip;
import io.github.harshitaseeja.commutepool.live.RiderUpdate;
import io.github.harshitaseeja.commutepool.live.RiderView;
import io.github.harshitaseeja.commutepool.live.Watcher;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingNotFoundException;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.time.Clock;
import java.util.Objects;

/**
 * Use case: a rider watches the trip they booked (framing §8.3). Opening a watch checks the
 * booking is theirs (one small database read, never the route); after that every update is
 * worked out in memory from the live events, by {@link RiderView}.
 */
public final class WatchTrip {

    private final Trips trips;
    private final LiveTripRegistry registry;
    private final LivePositions positions;
    private final Clock clock;

    public WatchTrip(Trips trips, LiveTripRegistry registry, LivePositions positions, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @throws BookingNotFoundException if there is no such trip, or it has no such booking
     * @throws NotYourBookingException  if the booking is another rider's
     */
    public Watcher open(TripId tripId, BookingId bookingId, RiderId rider) {
        Trips.BookingOnTrip found = trips.findBooking(tripId, bookingId)
                .orElseThrow(() -> new BookingNotFoundException(tripId, bookingId));
        Booking booking = found.booking();
        if (!booking.riderId().equals(rider)) {
            throw new NotYourBookingException(bookingId, rider);
        }
        return new Watcher(tripId, bookingId, booking.interval(), booking.status(), found.departure(),
                found.startedAt() != null);
    }

    /** What the rider sees now, from the latest stored position: for a new watcher. */
    public RiderUpdate current(Watcher watcher) {
        LiveEvent.Moved latest = positions.latest(watcher.tripId()).map(f -> LiveEvent.Moved.of(watcher.tripId(), f))
                .orElse(null);
        return RiderView.render(watcher, live(watcher), latest, clock.instant());
    }

    /** A watcher, and what its rider sees. */
    public record View(Watcher watcher, RiderUpdate update) {
    }

    /**
     * What the rider sees after the car moved. When the car is past the pickup of a rider still
     * shown as confirmed, their status is read once from the database first: the boarding event
     * may have been lost (pub/sub is at most once), and ending a boarded rider's view would be
     * wrong (review of M2).
     */
    public View after(Watcher watcher, LiveEvent.Moved moved) {
        Watcher seen = watcher.after(moved);
        LiveTrip live = live(seen);
        if (live != null && needsStatusCheck(seen, live, moved)) {
            seen = trips.findBooking(seen.tripId(), seen.bookingId())
                    .map(found -> watcher.withStatus(found.booking().status()).after(moved))
                    .orElse(seen);
        }
        return new View(seen, RiderView.render(seen, live, moved, clock.instant()));
    }

    private static boolean needsStatusCheck(Watcher watcher, LiveTrip live, LiveEvent.Moved moved) {
        return watcher.status() == BookingStatus.CONFIRMED && moved.shownPosition().isPresent()
                && RiderView.pastPickup(watcher, live, moved);
    }

    /** Nothing to look up before the start: a waiting rider costs no database read. */
    private LiveTrip live(Watcher watcher) {
        return watcher.started() ? registry.find(watcher.tripId()).orElse(null) : null;
    }
}
