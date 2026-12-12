package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class SearchBoundsTest {

    private static final Circle ANY = new Circle(new GeoPoint(12.95, 77.6), 1_000);
    private static final SearchBounds TEN_KM = new SearchBounds(ANY, ANY, 10_000);

    @Test
    void aRouteThroughBothEndsCanScoreAtMostOne() {
        assertThat(TEN_KM.bestScore(0, 0, 10_000)).isCloseTo(1.0, within(1e-6)).isGreaterThanOrEqualTo(1.0);
    }

    @Test
    void theBestMatchShrinksWithHowCloseTheRouteGetsToTheDestination() {
        assertThat(TEN_KM.bestScore(0, 2_500, 10_000)).isCloseTo(0.75, within(1e-6));
        assertThat(TEN_KM.bestScore(0, 10_000, 10_000)).isZero();
        assertThat(TEN_KM.bestScore(0, 15_000, 10_000)).as("never negative").isZero();
    }

    @Test
    void theBestRideShareShrinksWithTheWalkAndGrowsWithTheRoute() {
        assertThat(TEN_KM.bestScore(1_000, 0, 1_000)).isCloseTo(0.5, within(1e-6));
        assertThat(TEN_KM.bestScore(1_000, 0, 9_000)).isCloseTo(0.9, within(1e-6));
    }

    @Test
    void nothingToBoundWhenThereIsNoRideOrNowhereToGo() {
        assertThat(TEN_KM.bestScore(0, 0, 0)).isZero();
        assertThat(new SearchBounds(ANY, ANY, 0).bestScore(0, 0, 10_000)).isZero();
    }

    @Test
    void negativeLowerBoundsCountAsZero() {
        assertThat(TEN_KM.bestScore(-5, -5, 10_000)).isCloseTo(1.0, within(1e-6));
    }
}
