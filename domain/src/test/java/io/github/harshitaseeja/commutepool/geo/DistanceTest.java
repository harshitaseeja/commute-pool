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

    @Test
    void movedGoesTheRightDistanceAndWay() {
        GeoPoint from = new GeoPoint(12.95, 77.65);

        GeoPoint north = Distance.moved(from, 0, 500);
        GeoPoint east = Distance.moved(from, Math.PI / 2, 500);

        assertThat(Distance.meters(from, north)).isCloseTo(500, within(0.5));
        assertThat(Distance.meters(from, east)).isCloseTo(500, within(0.5));
        assertThat(north.lat()).isGreaterThan(from.lat());
        assertThat(east.lon()).isGreaterThan(from.lon());
    }

    @Test
    void theFastAsinMatchesTheLibraryOneToDoublePrecision() {
        java.util.SplittableRandom random = new java.util.SplittableRandom(3);
        for (int i = 0; i < 100_000; i++) {
            double x = 1e-9 + random.nextDouble() * 0.012; // both sides of the series' limit
            assertThat(Distance.asin(x)).isCloseTo(Math.asin(x), within(Math.ulp(Math.asin(x)) * 4));
        }
    }
}
