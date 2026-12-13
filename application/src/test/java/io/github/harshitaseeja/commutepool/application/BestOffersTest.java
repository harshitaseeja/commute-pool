package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.Walk;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BestOffersTest {

    private static final Instant T = Instant.parse("2026-12-14T03:00:00Z");

    /** An offer scoring exactly {@code match} (no walk), picked up at T + {@code pickupDelay} s. */
    private static Offer offer(long id, double match, long pickupDelay) {
        RoutePoint pickup = new RoutePoint(0, new GeoPoint(12.95, 77.6), 0, 0, true);
        RoutePoint drop = new RoutePoint(10, new GeoPoint(12.95, 77.7), 5_000, 500, true);
        return new Offer(new TripId(new UUID(0, id)), pickup, drop, new Walk(0, Duration.ZERO),
                T.plusSeconds(pickupDelay), T.plusSeconds(600), match, 1, 0, List.of(pickup.point(), drop.point()));
    }

    @Test
    void keepsTheBestAndDropsTheWorstWhenFull() {
        BestOffers best = new BestOffers(2);
        Offer low = offer(1, 0.5, 0);
        Offer mid = offer(2, 0.7, 0);
        Offer high = offer(3, 0.9, 0);

        best.add(mid);
        best.add(low);
        best.add(high);

        assertThat(best.bestFirst()).containsExactly(high, mid);
    }

    @Test
    void amongEqualScoresTheLaterPickupThenTheHigherIdGoesFirst() {
        BestOffers best = new BestOffers(2);
        Offer soonLowId = offer(1, 0.8, 0);
        Offer soonHighId = offer(2, 0.8, 0);
        Offer late = offer(3, 0.8, 60);

        best.add(late);
        best.add(soonHighId);
        best.add(soonLowId);

        assertThat(best.bestFirst()).containsExactly(soonLowId, soonHighId);
    }

    @Test
    void beatsABoundOnlyWhenFullAndStrictlyAbove() {
        BestOffers best = new BestOffers(2);
        best.add(offer(1, 0.8, 0));
        assertThat(best.beatsEvery(0.1)).as("not full yet").isFalse();

        best.add(offer(2, 0.6, 0));
        assertThat(best.beatsEvery(0.59)).isTrue();
        assertThat(best.beatsEvery(0.6)).as("an equal score could still win a tiebreak").isFalse();
        assertThat(best.beatsEvery(0.7)).isFalse();
    }

    @Test
    void needsRoomForAtLeastOne() {
        assertThatThrownBy(() -> new BestOffers(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
