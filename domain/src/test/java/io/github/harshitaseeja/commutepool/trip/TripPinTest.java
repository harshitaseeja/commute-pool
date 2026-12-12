package io.github.harshitaseeja.commutepool.trip;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TripPinTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "12345", "12a4", " 123"})
    void isExactlyFourDigits(String digits) {
        assertThatThrownBy(() -> new TripPin(digits)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void randomPinsKeepLeadingZeros() {
        SplittableRandom random = new SplittableRandom(7);
        for (int i = 0; i < 1_000; i++) {
            assertThat(TripPin.random(random).digits()).hasSize(4);
        }
    }

    @Test
    void neverPrintsTheDigits() {
        assertThat(new TripPin("4321").toString()).doesNotContain("4321");
    }
}
