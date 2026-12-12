package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RemindLateDriversTest {

    private static final Instant NOW = Instant.parse("2026-12-14T03:10:00Z");

    /** Late starts, each reminded once; records the window it was asked about. */
    private static final class FakeLateStarts implements LateStarts {
        final List<LateStart> late = new ArrayList<>();
        final Set<TripId> reminded = new HashSet<>();
        Instant askedFrom;
        Instant askedTo;

        @Override
        public List<LateStart> dueForReminder(Instant from, Instant to, int limit) {
            askedFrom = from;
            askedTo = to;
            return late.stream().filter(l -> !reminded.contains(l.trip())).limit(limit).toList();
        }

        @Override
        public boolean markReminded(TripId trip) {
            return reminded.add(trip);
        }
    }

    private final FakeLateStarts lateStarts = new FakeLateStarts();
    private final List<TripId> notified = new ArrayList<>();
    private final RemindLateDrivers job = new RemindLateDrivers(lateStarts, (driver, trip, departure) -> notified.add(trip),
            Clock.fixed(NOW, ZoneOffset.UTC));

    private LateStarts.LateStart late() {
        LateStarts.LateStart l = new LateStarts.LateStart(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()),
                NOW.minusSeconds(120));
        lateStarts.late.add(l);
        return l;
    }

    @Test
    void remindsEachLateDriverOnce() {
        LateStarts.LateStart a = late();
        LateStarts.LateStart b = late();

        assertThat(job.run()).isEqualTo(2);
        assertThat(job.run()).isZero();
        assertThat(notified).containsExactly(a.trip(), b.trip());
    }

    @Test
    void onlyTripsThatCanStillStart() {
        job.run();

        assertThat(lateStarts.askedFrom).isEqualTo(NOW.minus(Trip.LATEST_START));
        assertThat(lateStarts.askedTo).isEqualTo(NOW);
    }

    @Test
    void anotherServerThatMarkedFirstSendsIt() {
        LateStarts.LateStart a = new LateStarts.LateStart(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()),
                NOW.minusSeconds(120));
        // Read as due, but another server marks it before we do.
        LateStarts racing = new LateStarts() {
            @Override
            public List<LateStart> dueForReminder(Instant from, Instant to, int limit) {
                return List.of(a);
            }

            @Override
            public boolean markReminded(TripId trip) {
                return false;
            }
        };
        RemindLateDrivers racer = new RemindLateDrivers(racing, (d, t, dep) -> notified.add(t), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(racer.run()).isZero();
        assertThat(notified).isEmpty();
    }
}
