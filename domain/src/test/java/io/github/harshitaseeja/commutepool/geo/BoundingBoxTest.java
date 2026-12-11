package io.github.harshitaseeja.commutepool.geo;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.DoubleRange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BoundingBoxTest {

    /**
     * Never too small: any point within the radius is inside the box. Points are built by walking
     * a given distance in a given direction from the centre (the "destination point" formula).
     */
    @Property
    void containsEveryPointWithinTheRadius(@ForAll @DoubleRange(min = -60, max = 60) double lat,
                                           @ForAll @DoubleRange(min = -170, max = 170) double lon,
                                           @ForAll @DoubleRange(min = 1, max = 5_000) double radius,
                                           @ForAll @DoubleRange(min = 0, max = 1) double fraction,
                                           @ForAll @DoubleRange(min = 0, max = 360) double bearingDegrees) {
        GeoPoint center = new GeoPoint(lat, lon);
        GeoPoint inside = travel(center, radius * fraction * 0.999_999, bearingDegrees);

        assertThat(Distance.meters(center, inside)).isLessThanOrEqualTo(radius);
        assertThat(BoundingBox.around(center, radius).contains(inside)).isTrue();
    }

    @Test
    void excludesPointsClearlyOutside() {
        GeoPoint hsr = new GeoPoint(12.9121, 77.6446);
        BoundingBox box = BoundingBox.around(hsr, 1_000);
        assertThat(box.contains(new GeoPoint(12.94, 77.6446))).isFalse(); // ~3 km north
        assertThat(box.contains(new GeoPoint(12.9121, 77.67))).isFalse(); // ~2.7 km east
    }

    private static GeoPoint travel(GeoPoint from, double meters, double bearingDegrees) {
        double angle = meters / Distance.EARTH_RADIUS_METERS;
        double bearing = Math.toRadians(bearingDegrees);
        double lat1 = Math.toRadians(from.lat());
        double lon1 = Math.toRadians(from.lon());
        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angle) + Math.cos(lat1) * Math.sin(angle) * Math.cos(bearing));
        double lon2 = lon1 + Math.atan2(Math.sin(bearing) * Math.sin(angle) * Math.cos(lat1),
                Math.cos(angle) - Math.sin(lat1) * Math.sin(lat2));
        return new GeoPoint(Math.toDegrees(lat2), Math.toDegrees(lon2));
    }
}
