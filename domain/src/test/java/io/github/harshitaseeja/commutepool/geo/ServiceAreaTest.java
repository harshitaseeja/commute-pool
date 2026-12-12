package io.github.harshitaseeja.commutepool.geo;

import org.junit.jupiter.api.Test;

import static io.github.harshitaseeja.commutepool.geo.ServiceArea.BENGALURU;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceAreaTest {

    @Test
    void acceptsPointsInBengaluruIncludingTheEdge() {
        assertThatCode(() -> BENGALURU.requireInside(new GeoPoint(12.9177, 77.6233), "start")).doesNotThrowAnyException();
        assertThatCode(() -> BENGALURU.requireInside(new GeoPoint(13.25, 77.90), "start")).doesNotThrowAnyException();
    }

    @Test
    void refusesPointsElsewhereAndSaysWhich() {
        assertThatThrownBy(() -> BENGALURU.requireInside(new GeoPoint(22.5726, 88.3639), "destination")) // Kolkata
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("destination")
                .hasMessageContaining("Bengaluru");
        assertThatThrownBy(() -> BENGALURU.requireInside(new GeoPoint(12.95, 77.95), "start"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
