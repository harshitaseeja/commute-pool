package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whatever order booking requests and no-shows arrive in, the trip accepts exactly the bookings
 * that fit and the car is never over capacity at any point.
 */
class TripBookingPropertyTest {

    private static final Instant NOW = TestTrips.DEPARTURE.plusSeconds(60);
    private static final Route ROUTE = TestTrips.routeOfPoints(SeatMapPropertyTest.POINTS);

    /** Either a booking request, or "mark the n-th accepted booking a no-show" ({@code noShowOf >= 0}). */
    record Step(SeatInterval interval, int seats, int noShowOf) {
    }

    @Property
    void acceptsExactlyTheRequestsThatFitAndNeverOversells(@ForAll("steps") List<Step> steps,
                                                           @ForAll @IntRange(min = 1, max = 6) int capacity) {
        Trip trip = Trip.publish(TestIds.tripId(), TestIds.driverId(), ROUTE, TestTrips.DEPARTURE, capacity);
        List<Booking> accepted = new ArrayList<>();

        for (Step step : steps) {
            if (step.noShowOf() >= 0) {
                markNoShow(trip, accepted, step.noShowOf());
            } else {
                boolean shouldFit = SeatMapPropertyTest.slowFits(accepted, step.interval(), step.seats(), capacity);
                boolean booked = tryBook(trip, step);
                assertThat(booked).isEqualTo(shouldFit);
                if (booked) {
                    accepted.add(trip.bookings().getLast());
                }
            }
            assertNeverOverCapacity(trip, capacity);
        }
    }

    private static void markNoShow(Trip trip, List<Booking> accepted, int n) {
        if (n < accepted.size() && accepted.get(n).status() == BookingStatus.CONFIRMED) {
            TestTrips.markNoShow(trip, accepted.get(n).id());
        }
    }

    private static boolean tryBook(Trip trip, Step step) {
        try {
            trip.book(TestIds.bookingId(), TestIds.riderId(), step.interval(), step.seats(), TestIds.pin(), NOW);
            return true;
        } catch (NoSeatsLeftException e) {
            return false;
        }
    }

    private static void assertNeverOverCapacity(Trip trip, int capacity) {
        SeatMap seats = trip.seatMap(NOW);
        for (int i = 0; i <= ROUTE.lastIndex(); i++) {
            assertThat(seats.loadAt(i)).isLessThanOrEqualTo(capacity);
        }
    }

    @Provide
    Arbitrary<List<Step>> steps() {
        Arbitrary<Step> request = Combinators.combine(
                Arbitraries.integers().between(0, 19),
                Arbitraries.integers().between(1, 10),
                Arbitraries.integers().between(1, 3)
        ).as((start, length, seats) -> new Step(new SeatInterval(start, start + length), seats, -1));
        Arbitrary<Step> noShow = Arbitraries.integers().between(0, 11)
                .map(n -> new Step(new SeatInterval(0, 1), 1, n));
        return Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(4, request),
                net.jqwik.api.Tuple.of(1, noShow)
        ).list().ofMaxSize(16);
    }
}
