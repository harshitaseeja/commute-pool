package io.github.harshitaseeja.commutepool.geo;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeoPointTest {

    @ParameterizedTest
    @CsvSource({"91, 0", "-91, 0", "0, 181", "0, -181", "NaN, 0", "0, NaN", "Infinity, 0"})
    void rejectsImpossibleCoordinates(double lat, double lon) {
        assertThatThrownBy(() -> new GeoPoint(lat, lon)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsTheEdgesOfTheRange() {
        assertThat(new GeoPoint(90, 180).lat()).isEqualTo(90);
        assertThat(new GeoPoint(-90, -180).lon()).isEqualTo(-180);
    }

    @Test
    void towardsInterpolatesBetweenTheEnds() {
        GeoPoint a = new GeoPoint(12.0, 77.0);
        GeoPoint b = new GeoPoint(13.0, 78.0);
        assertThat(a.towards(b, 0)).isEqualTo(a);
        assertThat(a.towards(b, 1)).isEqualTo(b);
        assertThat(a.towards(b, 0.5)).isEqualTo(new GeoPoint(12.5, 77.5));
    }

    @ParameterizedTest
    @CsvSource({"-0.1", "1.1", "NaN"})
    void towardsRejectsFractionsOutsideZeroToOne(double t) {
        GeoPoint a = new GeoPoint(12.0, 77.0);
        assertThatThrownBy(() -> a.towards(a, t)).isInstanceOf(IllegalArgumentException.class);
    }
}
