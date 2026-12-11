package io.github.harshitaseeja.commutepool.geo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DistanceTest {

    @Test
    void oneDegreeOfLatitudeIsAbout111Km() {
        double d = Distance.meters(new GeoPoint(0, 0), new GeoPoint(1, 0));
        assertThat(d).isCloseTo(111_195, within(1.0));
    }

    @Test
    void samePointIsZero() {
        GeoPoint hsr = new GeoPoint(12.9121, 77.6446);
        assertThat(Distance.meters(hsr, hsr)).isZero();
    }

    @Test
    void isSymmetric() {
        GeoPoint hsr = new GeoPoint(12.9121, 77.6446);
        GeoPoint manyata = new GeoPoint(13.0475, 77.6200);
        assertThat(Distance.meters(hsr, manyata)).isEqualTo(Distance.meters(manyata, hsr));
    }

    @Test
    void hsrToManyataIsAbout15KmAsTheCrowFlies() {
        double d = Distance.meters(new GeoPoint(12.9121, 77.6446), new GeoPoint(13.0475, 77.6200));
        assertThat(d).isBetween(15_000.0, 15_600.0);
    }
}
