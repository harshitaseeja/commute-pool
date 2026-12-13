package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.testing.TestIds;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class OfferTest {

    private static final Instant T = Instant.parse("2026-12-14T03:00:00Z");

    private static final List<GeoPoint> PATH = List.of(new GeoPoint(12.95, 77.6), new GeoPoint(12.96, 77.6));

    private static RoutePoint at(int index, double offset) {
        return new RoutePoint(index, new GeoPoint(12.95, 77.6), offset, 0, true);
    }

    private static Offer offer(double walkMeters, double rideMeters, double match) {
        return new Offer(TestIds.tripId(), at(0, 0), at(10, rideMeters), new Walk(walkMeters, Duration.ZERO), T, T,
                match, 1.0, 0, PATH);
    }

    @Test
    void rankScoreDiscountsTheMatchByTheShareOnFoot() {
        assertThat(offer(0, 5_000, 0.9).rankScore()).isCloseTo(0.9, within(1e-9));
        assertThat(offer(1_000, 1_000, 0.9).rankScore()).isCloseTo(0.45, within(1e-9));
    }

    @Test
    void bestFirstPutsALongRideWithAShortWalkAheadOfTheReverse() {
        Offer shortWalkLongRide = offer(100, 8_000, 0.8);
        Offer longWalkShortRide = offer(900, 1_000, 0.9);
        List<Offer> offers = new ArrayList<>(List.of(longWalkShortRide, shortWalkLongRide));

        offers.sort(Offer.BEST_FIRST);

        assertThat(offers).containsExactly(shortWalkLongRide, longWalkShortRide);
    }

    @Test
    void bestFirstBreaksTiesByEarlierPickupThenTripIdWhateverTheInputOrder() {
        Walk walk = new Walk(100, Duration.ZERO);
        Offer later = new Offer(TestIds.tripId(), at(0, 0), at(10, 5_000), walk, T.plusSeconds(60),
                T.plusSeconds(600), 0.8, 1, 0, PATH);
        Offer sooner = new Offer(TestIds.tripId(), at(0, 0), at(10, 5_000), walk, T, T.plusSeconds(540),
                0.8, 1, 0, PATH);
        TripId low = new TripId(new UUID(0, 1));
        TripId high = new TripId(new UUID(0, 2));
        Offer soonerHighId = new Offer(high, at(0, 0), at(10, 5_000), walk, T, T.plusSeconds(540), 0.8, 1, 0, PATH);
        Offer soonerLowId = new Offer(low, at(0, 0), at(10, 5_000), walk, T, T.plusSeconds(540), 0.8, 1, 0, PATH);

        for (List<Offer> input : List.of(List.of(later, soonerHighId, soonerLowId), List.of(soonerLowId, later, soonerHighId))) {
            List<Offer> offers = new ArrayList<>(input);
            offers.sort(Offer.BEST_FIRST);
            assertThat(offers).containsExactly(soonerLowId, soonerHighId, later);
        }
        assertThat(Offer.BEST_FIRST.compare(sooner, later)).isNegative();
    }

    @Test
    void refusesImpossibleScores() {
        Walk walk = new Walk(0, Duration.ZERO);
        TripId id = TestIds.tripId();
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 50), walk, T, T, 1.2, 1, 0, PATH))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 50), walk, T, T, 0.5, Double.NaN, 0, PATH))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 0), walk, T, T, 0.5, 1, 0, PATH))
                .as("zero-length ride").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRidePathHasAtLeastThePickupAndTheDrop() {
        Walk walk = new Walk(0, Duration.ZERO);
        assertThatThrownBy(() -> new Offer(TestIds.tripId(), at(0, 0), at(10, 500), walk, T, T, 0.5, 1, 0,
                List.of(new GeoPoint(12.95, 77.6)))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dropMustComeAfterPickup() {
        assertThatThrownBy(() -> new Offer(TestIds.tripId(), at(5, 100), at(5, 100), new Walk(0, Duration.ZERO), T, T,
                0.5, 1, 0, PATH)).isInstanceOf(IllegalArgumentException.class);
    }
}
