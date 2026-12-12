package io.github.harshitaseeja.commutepool.app;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.application.BookSeat;
import io.github.harshitaseeja.commutepool.application.PublishTrip;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.NoSeatsLeftException;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The bug that matters most: two riders booking the same seat at the same moment, and both getting
 * it. Each test starts many bookings at once (on virtual threads, as in production) behind a
 * starting gate, then checks what was stored and what each rider was told.
 * Results without the lock: docs/experiments/001-last-seat-race.md.
 */
@SpringBootTest
@Import(PostgresContainer.class)
class SeatRaceTest {

    @Autowired
    PublishTrip publishTrip;

    @Autowired
    BookSeat bookSeat;

    @Autowired
    JdbcClient jdbc;

    enum Outcome { BOOKED, NO_SEATS, ERROR }

    record Request(SeatInterval interval, int seats) {
    }

    @RepeatedTest(10)
    void twentyRidersOneSeatOneWinner() throws Exception {
        TripId trip = publish(1);

        Map<Outcome, Long> outcomes = race(trip, Collections.nCopies(20, new Request(new SeatInterval(10, 20), 1)));

        assertThat(storedSeats(trip)).isEqualTo(1);
        assertThat(outcomes).containsEntry(Outcome.BOOKED, 1L).containsEntry(Outcome.NO_SEATS, 19L)
                .doesNotContainKey(Outcome.ERROR);
    }

    @RepeatedTest(5)
    void overlappingStretchesOnOneSeatOneWinner() throws Exception {
        TripId trip = publish(1);
        List<Request> requests = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            requests.add(new Request(new SeatInterval(10, 20), 1));
            requests.add(new Request(new SeatInterval(15, 25), 1));
        }

        Map<Outcome, Long> outcomes = race(trip, requests);

        assertThat(storedSeats(trip)).isEqualTo(1);
        assertThat(outcomes).containsEntry(Outcome.BOOKED, 1L).doesNotContainKey(Outcome.ERROR);
    }

    @RepeatedTest(5)
    void adjacentStretchesOnOneSeatBothWin() throws Exception {
        TripId trip = publish(1);

        Map<Outcome, Long> outcomes = race(trip, List.of(new Request(new SeatInterval(10, 15), 1),
                new Request(new SeatInterval(15, 20), 1)));

        assertThat(outcomes).containsEntry(Outcome.BOOKED, 2L);
        assertThat(storedSeats(trip)).isEqualTo(2);
    }

    @RepeatedTest(5)
    void multiSeatRequestsNeverOverfillTheCar() throws Exception {
        TripId trip = publish(3);

        Map<Outcome, Long> outcomes = race(trip, Collections.nCopies(10, new Request(new SeatInterval(10, 20), 2)));

        assertThat(outcomes).containsEntry(Outcome.BOOKED, 1L).doesNotContainKey(Outcome.ERROR);
        assertThat(storedSeats(trip)).isEqualTo(2);
    }

    @RepeatedTest(3)
    void identicalPublishesRacingKeepOneTripAndAllSucceed() throws Exception {
        TripId id = new TripId(UUID.randomUUID());
        PublishTrip.Command command = command(id, 2);
        List<Callable<Boolean>> publishes = Collections.nCopies(15, () -> publishTrip.publish(command).created());

        List<Boolean> created = runTogether(publishes);

        assertThat(created).containsOnlyOnce(true).hasSize(15);
        assertThat(jdbc.sql("select count(*) from trip where id = ?").param(id.value()).query(Integer.class).single())
                .isEqualTo(1);
    }

    private Map<Outcome, Long> race(TripId trip, List<Request> requests) throws Exception {
        List<Callable<Outcome>> riders = requests.stream().<Callable<Outcome>>map(r -> () -> tryToBook(trip, r)).toList();
        Map<Outcome, Long> counts = new EnumMap<>(Outcome.class);
        runTogether(riders).forEach(o -> counts.merge(o, 1L, Long::sum));
        return counts;
    }

    /** Starts every task at once behind a gate, on virtual threads, and collects the results. */
    private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<T>> futures = tasks.stream().map(t -> pool.submit(() -> {
                gate.await();
                return t.call();
            })).toList();
            gate.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        }
    }

    private Outcome tryToBook(TripId trip, Request r) {
        try {
            bookSeat.book(new BookSeat.Command(trip, new BookingId(UUID.randomUUID()), new RiderId(UUID.randomUUID()),
                    r.interval(), r.seats()));
            return Outcome.BOOKED;
        } catch (NoSeatsLeftException e) {
            return Outcome.NO_SEATS;
        } catch (RuntimeException e) {
            return Outcome.ERROR;
        }
    }

    private int storedSeats(TripId trip) {
        return jdbc.sql("select coalesce(sum(seats), 0) from booking where trip_id = ? and status = 'CONFIRMED'")
                .param(trip.value()).query(Integer.class).single();
    }

    private TripId publish(int seats) {
        TripId id = new TripId(UUID.randomUUID());
        publishTrip.publish(command(id, seats));
        return id;
    }

    private static PublishTrip.Command command(TripId id, int seats) {
        List<Vertex> route = List.of(new Vertex(new GeoPoint(12.95, 77.60), 0), new Vertex(new GeoPoint(12.95, 77.63), 324));
        return new PublishTrip.Command(id, new DriverId(UUID.randomUUID()), route, Instant.now().plus(1, ChronoUnit.DAYS), seats);
    }
}
