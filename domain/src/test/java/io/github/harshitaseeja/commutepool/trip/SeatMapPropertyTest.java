package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * jqwik generates hundreds of random booking sets and checks the fast seat map against a slow,
 * obviously-correct count at every point. If they ever disagree, jqwik shrinks the failing case to
 * the smallest booking set that still fails and prints it.
 */
class SeatMapPropertyTest {

    static final int POINTS = 30;
    private static final Instant NOW = Instant.parse("2026-12-14T02:00:00Z");

    @Property
    void fitsAgreesWithCountingEveryPoint(@ForAll("bookingSets") List<Booking> bookings,
                                          @ForAll @IntRange(min = 0, max = 19) int from,
                                          @ForAll @IntRange(min = 1, max = 10) int length,
                                          @ForAll @IntRange(min = 1, max = 3) int seats,
                                          @ForAll @IntRange(min = 1, max = 6) int capacity) {
        SeatInterval wanted = new SeatInterval(from, from + length);
        SeatMap map = SeatMap.of(bookings, POINTS, capacity, NOW);

        assertThat(map.fits(wanted, seats)).isEqualTo(slowFits(bookings, wanted, seats, capacity));
    }

    @Property
    void furthestDropIsTheLongestStretchThatFits(@ForAll("bookingSets") List<Booking> bookings,
                                                 @ForAll @IntRange(min = 0, max = 28) int pickup,
                                                 @ForAll @IntRange(min = 1, max = 3) int seats,
                                                 @ForAll @IntRange(min = 1, max = 6) int capacity) {
        int expected = pickup;
        for (int drop = pickup + 1; drop < POINTS; drop++) {
            if (slowFits(bookings, new SeatInterval(pickup, drop), seats, capacity)) {
                expected = drop;
            }
        }
        assertThat(SeatMap.of(bookings, POINTS, capacity, NOW).furthestDrop(pickup, seats)).isEqualTo(expected);
    }

    @Provide
    Arbitrary<List<Booking>> bookingSets() {
        Arbitrary<Booking> one = Combinators.combine(
                Arbitraries.integers().between(0, 19),
                Arbitraries.integers().between(1, 10),
                Arbitraries.integers().between(1, 3),
                Arbitraries.of(BookingStatus.class)
        ).as((start, length, seats, status) -> Booking.restore(TestIds.bookingId(), TestIds.riderId(),
                new SeatInterval(start, start + length), seats, TestIds.pin(), status, null, 0));
        return one.list().ofMaxSize(8);
    }

    static boolean slowFits(List<Booking> bookings, SeatInterval wanted, int seats, int capacity) {
        for (int x = wanted.fromIndex(); x < wanted.toIndex(); x++) {
            if (loadAt(bookings, x) + seats > capacity) {
                return false;
            }
        }
        return true;
    }

    private static int loadAt(List<Booking> bookings, int x) {
        int load = 0;
        for (Booking b : bookings) {
            if (b.status().holdsSeat() && b.interval().covers(x)) {
                load += b.seats();
            }
        }
        return load;
    }
}
