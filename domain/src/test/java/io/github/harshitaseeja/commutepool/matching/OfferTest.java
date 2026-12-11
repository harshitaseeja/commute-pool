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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class OfferTest {

    private static final Instant T = Instant.parse("2026-12-14T03:00:00Z");

    private static RoutePoint at(int index, double offset) {
        return new RoutePoint(index, new GeoPoint(12.95, 77.6), offset, 0, true);
    }

    private static Offer offer(double walkMeters, double rideMeters, double match) {
        return new Offer(TestIds.tripId(), at(0, 0), at(10, rideMeters), new Walk(walkMeters, Duration.ZERO), T, T,
                match, 1.0, 0);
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
    void refusesImpossibleScores() {
        Walk walk = new Walk(0, Duration.ZERO);
        TripId id = TestIds.tripId();
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 50), walk, T, T, 1.2, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 50), walk, T, T, 0.5, Double.NaN, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Offer(id, at(0, 0), at(1, 0), walk, T, T, 0.5, 1, 0))
                .as("zero-length ride").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dropMustComeAfterPickup() {
        assertThatThrownBy(() -> new Offer(TestIds.tripId(), at(5, 100), at(5, 100), new Walk(0, Duration.ZERO), T, T,
                0.5, 1, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
