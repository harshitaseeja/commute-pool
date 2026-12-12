package io.github.harshitaseeja.commutepool.geo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CircleTest {

    private static final GeoPoint SILK_BOARD = new GeoPoint(12.9177, 77.6233);

    @Test
    void containsPointsUpToTheRadiusInclusive() {
        GeoPoint north = new GeoPoint(12.9267, 77.6233); // ~1,000.8 m north
        double d = Distance.meters(SILK_BOARD, north);

        assertThat(new Circle(SILK_BOARD, d).contains(north)).isTrue();
        assertThat(new Circle(SILK_BOARD, d - 0.01).contains(north)).isFalse();
        assertThat(new Circle(SILK_BOARD, 0).contains(SILK_BOARD)).isTrue();
    }

    @Test
    void refusesNegativeOrNonFiniteRadii() {
        assertThatThrownBy(() -> new Circle(SILK_BOARD, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Circle(SILK_BOARD, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Circle(SILK_BOARD, Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
