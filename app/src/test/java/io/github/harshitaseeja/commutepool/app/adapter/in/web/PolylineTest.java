package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PolylineTest {

    @Test
    void matchesGooglesWorkedExample() {
        // From the algorithm's documentation page.
        List<GeoPoint> points = List.of(new GeoPoint(38.5, -120.2), new GeoPoint(40.7, -120.95),
                new GeoPoint(43.252, -126.453));
        assertThat(Polyline.encode(points)).isEqualTo("_p~iF~ps|U_ulLnnqC_mqNvxq`@");
    }

    @Test
    void roundsToFiveDecimals() {
        assertThat(Polyline.encode(List.of(new GeoPoint(12.951234, 77.600004))))
                .isEqualTo(Polyline.encode(List.of(new GeoPoint(12.95123, 77.6))));
    }

    @Test
    void anEmptyPathIsEmpty() {
        assertThat(Polyline.encode(List.of())).isEmpty();
    }
}
