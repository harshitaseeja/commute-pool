package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.trip.BookingStatus;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import io.github.harshitaseeja.commutepool.app.PostgresContainer;
import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.TripCandidate;
import io.github.harshitaseeja.commutepool.application.TripFilter;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.PickupWindow;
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
import java.util.ArrayList;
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

    private static final GeoPoint ROUTE_START = new GeoPoint(12.95, 77.60);
    private static final GeoPoint ROUTE_END = new GeoPoint(12.9512, 77.6345);

    /** Pickup and drop areas the test route passes through, and the window [from, to]. */
    private static TripFilter onTheRoute(Instant from, Instant to) {
        return new TripFilter(new Circle(ROUTE_START, 100), new Circle(ROUTE_END, 100), new PickupWindow(from, to));
    }

    /** ~3.7 km east in 400 s, stoppable for the first ~2.2 km. */
    private static Trip trip(Instant departure, int seats) {
        Route route = Route.densify(List.of(new Vertex(ROUTE_START, 0), new Vertex(ROUTE_END, 400)), 50,
                p -> p.lon() < 77.62);
        return Trip.publish(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()), route, departure, seats);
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
        Booking kept = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 2, new TripPin("1234"), NOW);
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
        Trip sameId = Trip.publish(first.id(), new DriverId(UUID.randomUUID()), first.route(), departure(3), 1);

        assertThat(trips.addIfAbsent(sameId)).isFalse();
        assertThat(trips.findById(first.id(), NOW).orElseThrow().seatCapacity()).isEqualTo(3);
    }

    @Test
    void bookingsAddedLaterAreLoadedInOrder() {
        Trip trip = trip(departure(4), 3);
        trips.addIfAbsent(trip);
        Booking a = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 1, new TripPin("1234"), NOW);
        trips.addBooking(trip.id(), a);
        Booking b = trip.book(bookingId(), riderId(), new SeatInterval(2, 6), 1, new TripPin("1234"), NOW);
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
        trips.addBooking(one.id(), one.book(shared, riderId(), new SeatInterval(0, 5), 1, new TripPin("1234"), NOW));
        Booking clash = other.book(shared, riderId(), new SeatInterval(0, 5), 1, new TripPin("1234"), NOW);

        assertThatThrownBy(() -> trips.addBooking(other.id(), clash)).isInstanceOf(BookingIdInUseException.class);
        assertThat(trips.findById(other.id(), NOW).orElseThrow().bookings()).isEmpty();
    }

    @Test
    void searchFindsTripsStillOnTheRoadInTheWindow() {
        // Each test trip takes 400 s on empty roads, so at most 1,000 s in the worst traffic.
        Instant pickup = departure(6);
        Trip finishedLongBefore = trip(pickup.minusSeconds(1_001), 2);
        Trip mightStillBeDriving = trip(pickup.minusSeconds(999), 2);
        Trip leavesAtTheEnd = trip(pickup.plusSeconds(600), 2);
        Trip leavesTooLate = trip(pickup.plusSeconds(601), 2);
        List.of(finishedLongBefore, mightStillBeDriving, leavesAtTheEnd, leavesTooLate).forEach(trips::addIfAbsent);

        assertThat(ids(trips.candidates(onTheRoute(pickup, pickup.plusSeconds(600)))))
                .containsExactlyInAnyOrder(mightStillBeDriving.id(), leavesAtTheEnd.id());
    }

    @Test
    void findAllLoadsTripsWithTheirBookingsAndLeavesOutUnknownIds() {
        Trip booked = trip(departure(15), 2);
        Trip empty = trip(departure(15), 2);
        booked.book(bookingId(), riderId(), new SeatInterval(1, 4), 1, new TripPin("1234"), NOW);
        trips.addIfAbsent(booked);
        trips.addIfAbsent(empty);

        List<Trip> found = trips.findAll(List.of(booked.id(), new TripId(UUID.randomUUID()), empty.id()), NOW);

        assertThat(found).containsExactlyInAnyOrder(booked, empty);
        assertThat(found).filteredOn(booked::equals).singleElement().satisfies(t -> assertThat(t.bookings()).hasSize(1));
        assertThat(trips.findAll(List.of(), NOW)).isEmpty();
    }

    /**
     * Search reads a route from the database once, then from memory (ADR-0009); booking always
     * reads the row. Shown by changing the stored route behind the adapter's back, which the
     * domain never does.
     */
    @Test
    void searchReusesALoadedRouteButBookingReadsTheRow() {
        Trip trip = trip(departure(17), 2);
        trips.addIfAbsent(trip);
        trips.findAll(List.of(trip.id()), NOW); // loads and caches the route
        jdbc.sql("update trip set point_lat = array(select x + 0.001 from unnest(point_lat) as x) where id = ?")
                .param(trip.id().value()).update();

        Route searched = trips.findAll(List.of(trip.id()), NOW).getFirst().route();
        Route booked = trips.findById(trip.id(), NOW).orElseThrow().route();

        assertThat(searched.points()).isEqualTo(trip.route().points());
        assertThat(booked.point(0).point().lat()).isEqualTo(trip.route().point(0).point().lat() + 0.001);
    }

    /**
     * Search ranks candidates by the best score they could reach (ADR-0008), from bounds the
     * database computes on the simplified corridor. They must never claim a route is further away
     * or shorter than it is.
     */
    @Test
    void candidateBoundsNeverOverstateDistancesOrUnderstateLength() {
        Instant when = departure(16);
        Trip trip = trip(when, 2);
        trips.addIfAbsent(trip);
        GeoPoint north = new GeoPoint(12.957, 77.615); // ~700 m north of the road
        GeoPoint east = new GeoPoint(12.953, 77.66);   // ~2.8 km beyond the route's end

        TripCandidate c = trips.candidates(within(new Circle(north, 1_000), new Circle(east, 5_000), when)).stream()
                .filter(x -> x.tripId().equals(trip.id())).findFirst().orElseThrow();

        assertThat(c.startToRouteAtLeast()).isLessThanOrEqualTo(closestApproach(trip, north)).isGreaterThan(600);
        assertThat(c.destinationToRouteAtLeast()).isLessThanOrEqualTo(closestApproach(trip, east)).isGreaterThan(2_600);
        assertThat(c.routeMetersAtMost()).isEqualTo(trip.route().lengthMeters());
    }

    /**
     * The bounds must stay safe where the corridor differs from the route: 22 m wiggles that
     * simplification flattens (only subtracting the tolerance keeps a point beyond a cut-off corner
     * honest), and 25 km east, where UTM reads ~50 m long (only the 1% margin covers that).
     */
    @Test
    void candidateBoundsStaySafeWhereTheCorridorAndProjectionDiffer() {
        List<Vertex> wiggles = new ArrayList<>();
        for (int i = 0; i <= 100; i++) {
            wiggles.add(new Vertex(new GeoPoint(12.95 + (i % 2) * 0.0002, 77.60 + i * 0.00046), i * 5));
        }
        Instant when = departure(18);
        Trip trip = Trip.publish(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()), Route.densify(wiggles, 50, p -> true), when, 2);
        trips.addIfAbsent(trip);
        GeoPoint beyondACorner = new GeoPoint(12.9502 + 0.003, 77.60 + 51 * 0.00046); // ~330 m north of corner 51
        GeoPoint farEast = new GeoPoint(12.95, 77.876);                                // ~25 km east of the end
        double toCorner = closestApproach(trip, beyondACorner);
        double toEnd = closestApproach(trip, farEast);

        TripCandidate c = trips.candidates(within(new Circle(beyondACorner, toCorner + 100),
                        new Circle(farEast, toEnd + 100), when)).stream()
                .filter(x -> x.tripId().equals(trip.id())).findFirst().orElseThrow();

        assertThat(c.startToRouteAtLeast()).isLessThanOrEqualTo(toCorner).isGreaterThan(toCorner - 40);
        assertThat(c.destinationToRouteAtLeast()).isLessThanOrEqualTo(toEnd).isGreaterThan(toEnd * 0.98);
    }

    @Test
    void searchFindsARoutePassingJustInsideThePickupRadius() {
        Instant when = departure(11);
        Trip trip = trip(when, 2);
        trips.addIfAbsent(trip);
        GeoPoint northOfRoute = new GeoPoint(12.959, 77.61); // ~1 km north of the road
        double toRoad = closestApproach(trip, northOfRoute);

        Circle justInside = new Circle(northOfRoute, toRoad);
        Circle wellOutside = new Circle(northOfRoute, toRoad - 150);

        assertThat(ids(trips.candidates(within(justInside, new Circle(ROUTE_END, 100), when)))).contains(trip.id());
        assertThat(ids(trips.candidates(within(wellOutside, new Circle(ROUTE_END, 100), when)))).doesNotContain(trip.id());
    }

    /**
     * East–west, UTM 43N measures ~0.2% longer than our haversine here. Over a 25 km radius (a
     * long commute at a low minMatch) that is ~50 m, more than the corridor tolerance: only the
     * adapter's 1% margin keeps this trip.
     */
    @Test
    void searchKeepsARouteJustInsideALargeRadiusEastOfIt() {
        Instant when = departure(14);
        Trip trip = trip(when, 2);
        trips.addIfAbsent(trip);
        GeoPoint farEast = new GeoPoint(12.9512, 77.865); // ~25 km east of the route's end

        assertThat(ids(trips.candidates(within(new Circle(ROUTE_START, 100),
                new Circle(farEast, closestApproach(trip, farEast)), when)))).contains(trip.id());
    }

    @Test
    void searchNeedsTheRouteToPassThroughBothAreas() {
        Instant when = departure(12);
        Trip trip = trip(when, 2);
        trips.addIfAbsent(trip);
        Circle elsewhere = new Circle(new GeoPoint(13.05, 77.60), 1_000); // ~11 km north

        assertThat(ids(trips.candidates(within(new Circle(ROUTE_START, 100), elsewhere, when)))).doesNotContain(trip.id());
        assertThat(ids(trips.candidates(within(elsewhere, new Circle(ROUTE_END, 100), when)))).doesNotContain(trip.id());
        assertThat(ids(trips.candidates(onTheRoute(when, when)))).contains(trip.id());
    }

    /** A filter for these two areas, with a one-minute window from {@code from}. */
    private static TripFilter within(Circle pickupArea, Circle dropArea, Instant from) {
        return new TripFilter(pickupArea, dropArea, new PickupWindow(from, from.plusSeconds(60)));
    }

    private static List<TripId> ids(List<TripCandidate> candidates) {
        return candidates.stream().map(TripCandidate::tripId).toList();
    }

    /** The straight-line distance from {@code p} to the nearest point of the trip's route. */
    private static double closestApproach(Trip trip, GeoPoint p) {
        return trip.route().geometry().stream().mapToDouble(q -> Distance.meters(p, q)).min().orElseThrow();
    }

    @Test
    void theStoredCorridorStaysWithinItsToleranceOfTheRoute() {
        // A zigzag that simplification must cut: 40 m wiggles every 50 m for ~5 km.
        List<Vertex> zigzag = new ArrayList<>();
        for (int i = 0; i <= 100; i++) {
            zigzag.add(new Vertex(new GeoPoint(12.95 + (i % 2) * 0.00036, 77.60 + i * 0.00046), i * 5));
        }
        Trip trip = Trip.publish(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()), Route.densify(zigzag, 50, p -> true), departure(13), 2);
        trips.addIfAbsent(trip);

        var stored = jdbc.sql("""
                        select free_flow_seconds, route_meters,
                               ST_NPoints(corridor) as corridor_points,
                               cardinality(point_lat) as points,
                               ST_HausdorffDistance(corridor, ST_Transform(ST_SetSRID(ST_MakeLine(array(
                                   select ST_MakePoint(x, y) from unnest(point_lon, point_lat) as p(x, y))), 4326), 32643))
                                   as furthest_m,
                               route_corridor_tolerance_m() as tolerance_m
                        from trip where id = ?""")
                .param(trip.id().value()).query().singleRow();

        assertThat((double) stored.get("free_flow_seconds")).isEqualTo(trip.route().freeFlowSeconds());
        assertThat((double) stored.get("route_meters")).isEqualTo(trip.route().lengthMeters());
        assertThat((int) stored.get("corridor_points")).isLessThan((int) stored.get("points"));
        assertThat((double) stored.get("furthest_m")).isLessThanOrEqualTo((double) stored.get("tolerance_m"));
    }

    @Test
    void aCorruptTripIsSkippedBySearchButFailsLoudlyWhenLoaded() {
        Instant when = departure(7);
        Trip trip = trip(when, 1);
        trips.addIfAbsent(trip);
        // Two riders on one seat, written behind the aggregate's back.
        for (int i = 0; i < 2; i++) {
            jdbc.sql("insert into booking (id, trip_id, rider_id, from_index, to_index, seats, status, pin)"
                            + " values (?, ?, ?, 0, 5, 1, 'CONFIRMED', '1234')")
                    .params(UUID.randomUUID(), trip.id().value(), UUID.randomUUID()).update();
        }

        assertThat(trips.findAll(List.of(trip.id()), NOW)).isEmpty();
        assertThatThrownBy(() -> trips.findById(trip.id(), NOW)).isInstanceOf(CorruptTripException.class);
    }

    @Test
    void theDatabaseAlsoRefusesTwoActiveBookingsForOneRider() {
        Trip trip = trip(departure(10), 3);
        trips.addIfAbsent(trip);
        UUID rider = UUID.randomUUID();
        String insert = "insert into booking (id, trip_id, rider_id, from_index, to_index, seats, status, pin)"
                + " values (?, ?, ?, 0, 5, 1, ?, '1234')";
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

    @Test
    void aStartedTripIsSearchedByItsStartTime() {
        Instant published = departure(20);
        Trip trip = trip(published, 2);
        trips.addIfAbsent(trip);
        Instant startedLate = published.plus(Duration.ofMinutes(25));

        trips.markStarted(trip.id(), startedLate);

        assertThat(trips.findById(trip.id(), NOW).orElseThrow().startedAt()).contains(startedLate);
        assertThat(trips.candidates(onTheRoute(published, published.plus(Duration.ofMinutes(10)))))
                .as("not yet left at the end of this window").isEmpty();
        assertThat(trips.candidates(onTheRoute(published, startedLate))).extracting(TripCandidate::tripId)
                .containsExactly(trip.id());
    }

    @Test
    void aTripStartsOnce() {
        Trip trip = trip(departure(21), 2);
        trips.addIfAbsent(trip);
        trips.markStarted(trip.id(), departure(21));

        assertThatThrownBy(() -> trips.markStarted(trip.id(), departure(21).plusSeconds(5)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void pinStatusAndArrivalComeBackAsSaved() {
        Trip trip = trip(departure(22), 2);
        Booking booked = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 1, new TripPin("0042"), NOW);
        trips.addIfAbsent(trip);
        Instant arrived = departure(22).plusSeconds(90).truncatedTo(ChronoUnit.MICROS);
        Booking boarded = Booking.restore(booked.id(), booked.riderId(), booked.interval(), 1, booked.pin(),
                BookingStatus.BOARDED, arrived, 0);

        trips.updateBooking(trip.id(), boarded);

        Booking loaded = trips.findById(trip.id(), NOW).orElseThrow().bookings().getFirst();
        assertThat(loaded.pin()).isEqualTo(new TripPin("0042"));
        assertThat(loaded.status()).isEqualTo(BookingStatus.BOARDED);
        assertThat(loaded.driverArrivedAt()).contains(arrived);
    }

    @Test
    void updatingABookingOfAnotherTripFails() {
        Trip trip = trip(departure(23), 2);
        Booking booked = trip.book(bookingId(), riderId(), new SeatInterval(0, 5), 1, new TripPin("0042"), NOW);
        trips.addIfAbsent(trip);

        assertThatThrownBy(() -> trips.updateBooking(new TripId(UUID.randomUUID()), booked))
                .isInstanceOf(IllegalStateException.class);
    }
}
