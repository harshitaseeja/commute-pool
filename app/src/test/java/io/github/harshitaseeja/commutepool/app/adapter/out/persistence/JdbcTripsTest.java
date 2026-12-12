package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.app.PostgresContainer;
import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(PostgresContainer.class)
class JdbcTripsTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    Trips trips;

    @Autowired
    Transactions transactions;

    @Autowired
    JdbcClient jdbc;

    /** A unique far-future day per test, so other tests' trips never fall in the window. */
    private static Instant departure(int dayOffset) {
        return NOW.plus(Duration.ofDays(1_000 + dayOffset));
    }

    private static Trip trip(Instant departure, int seats) {
        Route route = Route.densify(List.of(new Vertex(new GeoPoint(12.95, 77.60), 0),
                new Vertex(new GeoPoint(12.9512, 77.6345), 400)), 50, p -> p.lon() < 77.62);
        return Trip.publish(new TripId(UUID.randomUUID()), route, departure, seats);
    }

    private static BookingId bookingId() {
        return new BookingId(UUID.randomUUID());
    }

    private static RiderId riderId() {
        return new RiderId(UUID.randomUUID());
    }

    @Test
    void tripComesBackExactlyAsSaved() {
        Trip trip = trip(departure(1), 3);
        Booking kept = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 2, NOW);
        assertThat(trips.addIfAbsent(trip)).isTrue();

        Trip loaded = trips.findById(trip.id(), NOW).orElseThrow();

        assertThat(loaded.route().points()).isEqualTo(trip.route().points());
        assertThat(loaded.departure()).isEqualTo(trip.departure());
        assertThat(loaded.seatCapacity()).isEqualTo(3);
        assertThat(loaded.bookings()).singleElement().satisfies(b -> {
            assertThat(b.id()).isEqualTo(kept.id());
            assertThat(b.riderId()).isEqualTo(kept.riderId());
            assertThat(b.interval()).isEqualTo(kept.interval());
            assertThat(b.seats()).isEqualTo(2);
        });
    }

    @Test
    void addingATripWhoseIdIsTakenWritesNothing() {
        Trip first = trip(departure(2), 3);
        trips.addIfAbsent(first);
        Trip sameId = Trip.publish(first.id(), first.route(), departure(3), 1);

        assertThat(trips.addIfAbsent(sameId)).isFalse();
        assertThat(trips.findById(first.id(), NOW).orElseThrow().seatCapacity()).isEqualTo(3);
    }

    @Test
    void bookingsAddedLaterAreLoadedInOrder() {
        Trip trip = trip(departure(4), 3);
        trips.addIfAbsent(trip);
        Booking a = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 1, NOW);
        trips.addBooking(trip.id(), a);
        Booking b = trip.book(bookingId(), riderId(), new SeatInterval(2, 6), 1, NOW);
        trips.addBooking(trip.id(), b);

        assertThat(trips.findById(trip.id(), NOW).orElseThrow().bookings()).containsExactly(a, b);
    }

    @Test
    void aBookingIdUsedOnAnotherTripIsRefusedNotSilentlyDropped() {
        Trip one = trip(departure(5), 3);
        Trip other = trip(departure(5), 3);
        trips.addIfAbsent(one);
        trips.addIfAbsent(other);
        BookingId shared = bookingId();
        trips.addBooking(one.id(), one.book(shared, riderId(), new SeatInterval(0, 5), 1, NOW));
        Booking clash = other.book(shared, riderId(), new SeatInterval(0, 5), 1, NOW);

        assertThatThrownBy(() -> trips.addBooking(other.id(), clash)).isInstanceOf(BookingIdInUseException.class);
        assertThat(trips.findById(other.id(), NOW).orElseThrow().bookings()).isEmpty();
    }

    @Test
    void searchScanFindsTripsStillOnTheRoadInTheWindow() {
        // Each test trip takes 400 s on empty roads, so at most 1,000 s in the worst traffic.
        Instant pickup = departure(6);
        Trip finishedLongBefore = trip(pickup.minusSeconds(1_001), 2);
        Trip mightStillBeDriving = trip(pickup.minusSeconds(999), 2);
        Trip leavesAtTheEnd = trip(pickup.plusSeconds(600), 2);
        Trip leavesTooLate = trip(pickup.plusSeconds(601), 2);
        mightStillBeDriving.book(bookingId(), riderId(), new SeatInterval(1, 4), 1, NOW);
        List.of(finishedLongBefore, mightStillBeDriving, leavesAtTheEnd, leavesTooLate).forEach(trips::addIfAbsent);

        List<Trip> found = trips.couldBeDrivingBetween(pickup, pickup.plusSeconds(600), NOW);

        assertThat(found).containsExactly(mightStillBeDriving, leavesAtTheEnd);
        assertThat(found.getFirst().bookings()).hasSize(1);
        assertThat(found.getLast().bookings()).isEmpty();
    }

    @Test
    void aCorruptTripIsSkippedBySearchButFailsLoudlyWhenLoaded() {
        Instant when = departure(7);
        Trip trip = trip(when, 1);
        trips.addIfAbsent(trip);
        // Two riders on one seat, written behind the aggregate's back.
        for (int i = 0; i < 2; i++) {
            jdbc.sql("insert into booking (id, trip_id, rider_id, from_index, to_index, seats, status)"
                            + " values (?, ?, ?, 0, 5, 1, 'CONFIRMED')")
                    .params(UUID.randomUUID(), trip.id().value(), UUID.randomUUID()).update();
        }

        assertThat(trips.couldBeDrivingBetween(when, when.plusSeconds(60), NOW)).doesNotContain(trip);
        assertThatThrownBy(() -> trips.findById(trip.id(), NOW)).isInstanceOf(CorruptTripException.class);
    }

    @Test
    void theDatabaseAlsoRefusesTwoActiveBookingsForOneRider() {
        Trip trip = trip(departure(10), 3);
        trips.addIfAbsent(trip);
        UUID rider = UUID.randomUUID();
        String insert = "insert into booking (id, trip_id, rider_id, from_index, to_index, seats, status)"
                + " values (?, ?, ?, 0, 5, 1, ?)";
        jdbc.sql(insert).params(UUID.randomUUID(), trip.id().value(), rider, "NO_SHOW").update();
        jdbc.sql(insert).params(UUID.randomUUID(), trip.id().value(), rider, "CONFIRMED").update();

        assertThatThrownBy(() -> jdbc.sql(insert).params(UUID.randomUUID(), trip.id().value(), rider, "CONFIRMED").update())
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void unknownTripIsEmpty() {
        assertThat(trips.findById(new TripId(UUID.randomUUID()), NOW)).isEmpty();
    }

    @Test
    void lockingOutsideATransactionIsRefused() {
        Trip trip = trip(departure(8), 1);
        trips.addIfAbsent(trip);
        assertThatThrownBy(() -> trips.lockById(trip.id(), NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aSecondLockerGivesUpAfterTheLockTimeout() throws Exception {
        Trip trip = trip(departure(9), 1);
        trips.addIfAbsent(trip);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> transactions.inTransaction(() -> {
            trips.lockById(trip.id(), NOW);
            locked.countDown();
            await(release);
            return null;
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

        long started = System.nanoTime();
        assertThatThrownBy(() -> transactions.inTransaction(() -> trips.lockById(trip.id(), NOW)))
                .isInstanceOf(TripBusyException.class);
        Duration waited = Duration.ofNanos(System.nanoTime() - started);

        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        assertThat(waited).isBetween(Duration.ofMillis(1_900), Duration.ofSeconds(5));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
