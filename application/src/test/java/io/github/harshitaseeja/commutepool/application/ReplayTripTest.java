package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.RiderUpdate;
import io.github.harshitaseeja.commutepool.live.Watcher;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A replay end to end on fakes: the pacer moves the clock, the executor runs the drive at once. */
class ReplayTripTest {

    private final LiveTripsFixture f = new LiveTripsFixture();
    /** Runs nothing until told: lets a test look at the replay before and after the drive. */
    private Runnable pending;
    private final ExecutorService later = new AbstractExecutorService() {
        @Override public void execute(Runnable task) { pending = task; }
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long t, TimeUnit u) { return true; }
    };
    private final ReplayTrip replay = new ReplayTrip(f.trips, f.transactions, f.startTrip, f.boarding, f.registry,
            f.positions, f.feed, new SplittableRandom(4), later, duration -> f.clock.advance(duration), f.clock,
            new ReplayTrip.Settings(10, 2));

    @Test
    void replaysTheVisitorsStretchOnACopyAndCleansUp() {
        f.clock.set(DEPARTURE.minusSeconds(86_400)); // the booked trip is tomorrow
        ReplayTrip.Started started = replay.start(f.tripId, f.bookingId, f.rider);
        Watcher watcher = f.watchTrip.open(started.tripId(), started.bookingId(), f.rider);

        pending.run();

        assertThat(started.tripId()).isNotEqualTo(f.tripId);
        assertThat(f.feed.of(LiveEvent.BookingChanged.class)).extracting(LiveEvent.BookingChanged::status)
                .containsExactly(BookingStatus.BOARDED);
        LiveEvent.Moved last = f.feed.of(LiveEvent.Moved.class).getLast();
        assertThat(last.progressIndex()).isGreaterThanOrEqualTo(LiveTripsFixture.STRETCH.toIndex());
        Watcher boarded = watcher.withStatus(BookingStatus.BOARDED);
        assertThat(f.watchTrip.after(boarded, last).update())
                .isEqualTo(new RiderUpdate.Ended(RiderUpdate.Ended.Reason.DROPPED));
        assertThat(f.trips.findById(started.tripId(), f.clock.instant())).as("copy deleted").isEmpty();
        assertThat(f.trips.findById(f.tripId, f.clock.instant())).as("original untouched").isPresent();
    }

    @Test
    void oneReplayPerRiderAtATime() {
        replay.start(f.tripId, f.bookingId, f.rider);

        assertThatThrownBy(() -> replay.start(f.tripId, f.bookingId, f.rider))
                .isInstanceOf(io.github.harshitaseeja.commutepool.trip.TripRuleException.class);
    }

    @Test
    void theCopyHasTheOriginalDriverSoNoOtherDriverGetsZones() {
        f.clock.set(DEPARTURE.minusSeconds(86_400));

        ReplayTrip.Started started = replay.start(f.tripId, f.bookingId, f.rider);

        assertThat(f.trips.findById(started.tripId(), f.clock.instant()).orElseThrow().driverId())
                .isEqualTo(Fixtures.DRIVER);
        assertThat(f.zones.byDriver.keySet()).containsOnly(Fixtures.DRIVER);
    }

    @Test
    void aFailedStartLeavesNoCopyBehind() {
        f.clock.set(DEPARTURE.plusSeconds(86_400)); // a day on: only a copy (leaving now) could count as active
        ReplayTrip broken = new ReplayTrip(f.trips, f.transactions, f.startTrip, f.boarding, f.registry, f.positions,
                f.feed, new SplittableRandom(4), new AbstractExecutorService() {
                    @Override public void execute(Runnable task) { throw new java.util.concurrent.RejectedExecutionException("down"); }
                    @Override public void shutdown() { }
                    @Override public List<Runnable> shutdownNow() { return List.of(); }
                    @Override public boolean isShutdown() { return true; }
                    @Override public boolean isTerminated() { return true; }
                    @Override public boolean awaitTermination(long t, TimeUnit u) { return true; }
                }, d -> { }, f.clock, new ReplayTrip.Settings(10, 2));

        assertThatThrownBy(() -> broken.start(f.tripId, f.bookingId, f.rider))
                .isInstanceOf(java.util.concurrent.RejectedExecutionException.class);

        assertThat(f.trips.activeBookings(f.rider, f.clock.instant().minusSeconds(3_600)))
                .as("the copy and its booking were deleted").isZero();
    }

    @Test
    void onlyTheRiderWhoBookedCanReplay() {
        assertThatThrownBy(() -> replay.start(f.tripId, f.bookingId, new RiderId(UUID.randomUUID())))
                .isInstanceOf(NotYourBookingException.class);
    }

    @Test
    void theCarReachesEachPointOnTheSimulatedClock() {
        var route = f.trips.findById(f.tripId, DEPARTURE).orElseThrow().route();
        double secondsTo100 = route.point(100).freeFlowSeconds();

        assertThat(ReplayTrip.pointAt(route, 2.0, java.time.Duration.ofMillis(Math.round(secondsTo100 * 2 * 1000))))
                .isEqualTo(100);
        assertThat(ReplayTrip.pointAt(route, 1.0, java.time.Duration.ZERO)).isZero();
        assertThat(TrafficModel.EMPTY_ROADS.factorFor(DEPARTURE)).isEqualTo(1.0);
    }
}
