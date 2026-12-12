package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.LiveTrip;
import io.github.harshitaseeja.commutepool.live.PositionFix;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.BookingNotFoundException;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Semaphore;
import java.util.random.RandomGenerator;

/**
 * Demo use case: "watch a trip" (framing §10). The visitor's booking is tomorrow, so we can't
 * show it live; instead its trip is replayed now, sped up, through the real live path: a copy of
 * the trip leaves now with the visitor booked on the same stretch, a driver bot starts it and
 * drives the route, and the visitor watches the copy's stream like any rider.
 *
 * <p>The bot reports positions on a simulated clock running {@code speed} times faster: each fix
 * is timestamped where the car would be in real time, so map matching, privacy zones, ETAs and
 * the rider's view all work on believable times. That is also why it publishes fixes directly
 * instead of through {@link ReportPosition}, which refuses reports from the future. At the pickup
 * the bot boards the visitor with their PIN, so the view carries on to the drop.
 *
 * <p>The copy is full (its seats are the visitor's), so no search offers it, and it is deleted
 * shortly after the drop.
 */
public final class ReplayTrip implements AutoCloseable {

    /** The JDK's own logger: the application module depends on no logging library. */
    private static final System.Logger log = System.getLogger(ReplayTrip.class.getName());

    /** Real time between two of the bot's reports. */
    public static final Duration TICK = Duration.ofSeconds(1);
    /** The copy is deleted this long after the drop, when the visitor has seen the end. */
    public static final Duration LINGER = Duration.ofSeconds(30);

    /** How fast, and how many at once. */
    public record Settings(int speed, int maxConcurrent) {
        public Settings {
            if (speed < 1 || maxConcurrent < 1) {
                throw new IllegalArgumentException("speed and max concurrent replays must be positive");
            }
        }
    }

    /** What the visitor needs to watch the replay: the copy's ids, and their PIN on it. */
    public record Started(TripId tripId, BookingId bookingId, TripPin pin) {
    }

    /** Sleeps between ticks: real time in production, nothing in tests. */
    @FunctionalInterface
    public interface Pacer {
        void pause(Duration duration) throws InterruptedException;
    }

    private final Trips trips;
    private final Transactions transactions;
    private final StartTrip startTrip;
    private final RiderBoarding boarding;
    private final LiveTripRegistry registry;
    private final LivePositions positions;
    private final LiveFeed feed;
    private final RandomGenerator random;
    private final ExecutorService executor;
    private final Pacer pacer;
    private final Clock clock;
    private final Settings settings;
    private final Semaphore running;
    private final Set<RiderId> riders = ConcurrentHashMap.newKeySet();

    public ReplayTrip(Trips trips, Transactions transactions, StartTrip startTrip, RiderBoarding boarding,
                      LiveTripRegistry registry, LivePositions positions, LiveFeed feed, RandomGenerator random,
                      ExecutorService executor, Pacer pacer, Clock clock, Settings settings) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.startTrip = Objects.requireNonNull(startTrip, "startTrip");
        this.boarding = Objects.requireNonNull(boarding, "boarding");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.positions = Objects.requireNonNull(positions, "positions");
        this.feed = Objects.requireNonNull(feed, "feed");
        this.random = Objects.requireNonNull(random, "random");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.pacer = Objects.requireNonNull(pacer, "pacer");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.running = new Semaphore(settings.maxConcurrent());
    }

    /**
     * @throws TripNotFoundException    if there is no such trip
     * @throws BookingNotFoundException if it has no such booking
     * @throws NotYourBookingException  if the booking is another rider's
     * @throws ReplayBusyException      if this rider already has a replay running, or too many are
     * @throws io.github.harshitaseeja.commutepool.trip.TripRuleException if the booking no longer holds a seat
     */
    public Started start(TripId originalId, BookingId bookingId, RiderId rider) {
        Trip original = trips.findById(originalId, clock.instant()).orElseThrow(() -> new TripNotFoundException(originalId));
        Booking booking = original.booking(bookingId)
                .orElseThrow(() -> new BookingNotFoundException(originalId, bookingId));
        if (!booking.riderId().equals(rider)) {
            throw new NotYourBookingException(bookingId, rider);
        }
        if (!booking.status().holdsSeat()) {
            throw new TripRuleException("booking " + bookingId.value() + " is " + booking.status() + ": nothing to replay");
        }
        reserve(rider);
        Copy copy = null;
        try {
            copy = publishCopy(original, booking);
            startTrip.start(copy.trip().id(), copy.trip().driverId());
            Copy started = copy;
            executor.execute(() -> drive(started, rider));
            return new Started(copy.trip().id(), copy.booking().id(), copy.booking().pin());
        } catch (RuntimeException e) {
            if (copy != null) {
                deleteQuietly(copy.trip().id()); // never leave a half-started copy behind
            }
            release(rider);
            throw e;
        }
    }

    /**
     * Stops every running replay; each deletes its copy on the way out. Called at shutdown, so a
     * redeploy doesn't leave copies (and their bookings) behind for a day.
     */
    @Override
    public void close() {
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The copy, leaving now, full, with the visitor on their stretch. */
    private record Copy(Trip trip, Booking booking) {
    }

    /**
     * The copy has the original's driver: their privacy zones already exist and apply, and a
     * replay draws no new zones of its own (a new driver per replay left two rows each forever).
     */
    private Copy publishCopy(Trip original, Booking booking) {
        Instant now = clock.instant();
        Trip copy = Trip.publish(new TripId(newUuid()), original.driverId(), original.route(),
                now.plus(Duration.ofMinutes(1)).truncatedTo(ChronoUnit.SECONDS), booking.seats());
        Booking seat = copy.book(new BookingId(newUuid()), booking.riderId(), booking.interval(), booking.seats(),
                TripPin.random(random), now);
        transactions.inTransaction(() -> trips.addIfAbsent(copy));
        return new Copy(copy, seat);
    }

    /** The bot's drive: one fix per tick until the drop, then a short linger and the copy is gone. */
    private void drive(Copy copy, RiderId rider) {
        TripId id = copy.trip().id();
        try {
            LiveTrip live = registry.find(id).orElseThrow();
            Route route = live.route();
            boolean boarded = false;
            for (int index = 0; index < route.lastIndex(); ) {
                pacer.pause(TICK);
                Duration simulated = Duration.between(live.startedAt(), clock.instant()).multipliedBy(settings.speed());
                index = pointAt(route, live.trafficFactor(), simulated);
                PositionFix fix = report(live, route.point(index), live.startedAt().plus(simulated));
                if (!boarded && fix.progressIndex() >= copy.booking().interval().fromIndex()) {
                    boarding.board(id, copy.booking().id(), copy.trip().driverId(), copy.booking().pin());
                    boarded = true;
                }
                if (fix.progressIndex() >= copy.booking().interval().toIndex()) {
                    break;
                }
            }
            pacer.pause(LINGER);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.log(System.Logger.Level.WARNING, "Replay of trip " + id.value() + " failed", e);
        } finally {
            deleteQuietly(id);
            release(rider);
        }
    }

    /** Stores and publishes a fix, as a report would, privacy zones included. */
    private PositionFix report(LiveTrip live, RoutePoint point, Instant at) {
        PositionFix fix = live.locate(point.point(), at, positions.latest(live.tripId()).orElse(null));
        positions.put(live.tripId(), fix);
        feed.publish(LiveEvent.Moved.of(live.tripId(), fix));
        return fix;
    }

    /** The last route point the car has reached {@code simulated} after the start. */
    static int pointAt(Route route, double trafficFactor, Duration simulated) {
        double seconds = simulated.toMillis() / 1000.0 / trafficFactor;
        int index = 0;
        while (index < route.lastIndex() && route.point(index + 1).freeFlowSeconds() <= seconds) {
            index++;
        }
        return index;
    }

    private void reserve(RiderId rider) {
        if (!riders.add(rider)) {
            throw new TripRuleException("a replay is already running for this rider");
        }
        if (!running.tryAcquire()) {
            riders.remove(rider);
            throw new ReplayBusyException("too many replays running; try again in a minute");
        }
    }

    private void release(RiderId rider) {
        riders.remove(rider);
        running.release();
    }

    private void deleteQuietly(TripId id) {
        try {
            transactions.inTransaction(() -> {
                trips.delete(id);
                return null;
            });
        } catch (RuntimeException e) {
            log.log(System.Logger.Level.WARNING, "Couldn't delete replay trip " + id.value() + "; retention will", e);
        }
    }

    private UUID newUuid() {
        return new UUID(random.nextLong(), random.nextLong());
    }
}
