package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class WalkTest {

    @ParameterizedTest
    @ValueSource(doubles = {-1, Double.NaN, Double.POSITIVE_INFINITY})
    void refusesImpossibleDistances(double meters) {
        assertThatThrownBy(() -> new Walk(meters, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesNegativeDurations() {
        assertThatThrownBy(() -> new Walk(10, Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void straightLineWalkingAppliesTheDetourAndSpeed() {
        GeoPoint a = new GeoPoint(12.95, 77.60);
        GeoPoint b = new GeoPoint(12.96, 77.60); // ~1,112 m north

        Walk walk = new StraightLineWalking(1.5, 1.0).walk(a, b).orElseThrow();

        assertThat(walk.meters()).isCloseTo(1_668, within(1.0));
        assertThat(walk.duration().toSeconds()).isBetween(1_667L, 1_669L);
    }

    @Test
    void straightLineWalkingRefusesAShortcutFactor() {
        assertThatThrownBy(() -> StraightLineWalking.withDetour(0.9)).isInstanceOf(IllegalArgumentException.class);
    }
}
