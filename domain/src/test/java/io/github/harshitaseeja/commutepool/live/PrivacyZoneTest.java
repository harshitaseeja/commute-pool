package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import net.jqwik.api.constraints.LongRange;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class PrivacyZoneTest {

    @Property
    void aNewZoneShieldsThePlaceWithoutCentringOnIt(@ForAll @DoubleRange(min = 12.8, max = 13.2) double lat,
                                                    @ForAll @DoubleRange(min = 77.4, max = 77.8) double lon,
                                                    @ForAll @LongRange long seed) {
        GeoPoint home = new GeoPoint(lat, lon);

        PrivacyZone zone = PrivacyZone.around(home, new SplittableRandom(seed));

        assertThat(zone.radiusMeters()).isBetween(PrivacyZone.MIN_RADIUS_METERS, PrivacyZone.MAX_RADIUS_METERS);
        assertThat(zone.shields(home)).isTrue();
        assertThat(zone.covers(home)).isTrue();
        assertThat(Distance.meters(zone.centre(), home))
                .isLessThanOrEqualTo(zone.radiusMeters() - PrivacyZone.MIN_INSET_METERS + 1);
    }

    @Test
    void theCentreIsSpreadOverTheDiscNotPiledOnThePlace() {
        GeoPoint home = new GeoPoint(12.95, 77.65);
        SplittableRandom random = new SplittableRandom(1);
        int n = 20_000;
        int innerHalf = 0;
        for (int i = 0; i < n; i++) {
            PrivacyZone zone = PrivacyZone.around(home, random);
            double maxOffset = zone.radiusMeters() - PrivacyZone.MIN_INSET_METERS;
            if (Distance.meters(zone.centre(), home) <= maxOffset / Math.sqrt(2)) {
                innerHalf++;
            }
        }
        // Uniform by area: the inner disc of radius R/√2 holds half the area, so ~half the centres.
        assertThat(innerHalf / (double) n).isCloseTo(0.5, within(0.02));
    }

    @Test
    void coversByStraightLine() {
        PrivacyZone zone = new PrivacyZone(new GeoPoint(12.95, 77.65), 500);

        assertThat(zone.covers(Distance.moved(zone.centre(), 1, 499))).isTrue();
        assertThat(zone.covers(Distance.moved(zone.centre(), 1, 501))).isFalse();
        assertThat(zone.shields(Distance.moved(zone.centre(), 1, 349))).isTrue();
        assertThat(zone.shields(Distance.moved(zone.centre(), 1, 351))).as("too close to the edge").isFalse();
    }

    @Test
    void radiusStaysInRange() {
        GeoPoint c = new GeoPoint(12.95, 77.65);
        assertThatThrownBy(() -> new PrivacyZone(c, 399)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PrivacyZone(c, 701)).isInstanceOf(IllegalArgumentException.class);
    }
}
