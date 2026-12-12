package io.github.harshitaseeja.commutepool.simulator.routing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class RouteTimesTest {

    // Three vertices along a parallel: the first gap ~1 km, the second ~3 km ([lon, lat], like GraphHopper).
    private static final List<List<Double>> COORDS = List.of(
            List.of(77.60, 12.95), List.of(77.6092, 12.95), List.of(77.6368, 12.95));

    @Test
    void oneSpanIsSharedByLength() {
        List<TimedPoint> timed = RouteTimes.timed(COORDS, List.of(List.of(0, 2, 400_000)));

        assertThat(timed.get(0).seconds()).isZero();
        assertThat(timed.get(1).seconds()).isCloseTo(100, within(0.5));
        assertThat(timed.get(2).seconds()).isCloseTo(400, within(1e-9));
    }

    @Test
    void spansAddUp() {
        List<TimedPoint> timed = RouteTimes.timed(COORDS, List.of(List.of(0, 1, 60_000), List.of(1, 2, 90_000)));

        assertThat(timed).extracting(TimedPoint::seconds).containsExactly(0.0, 60.0, 150.0);
    }

    @Test
    void spansWithGapsOrNotReachingTheEndAreRefused() {
        assertThatThrownBy(() -> RouteTimes.timed(COORDS, List.of(List.of(1, 2, 1_000))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RouteTimes.timed(COORDS, List.of(List.of(0, 1, 1_000))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void coordinatesComeBackAsLatLon() {
        TimedPoint first = RouteTimes.timed(COORDS, List.of(List.of(0, 2, 1_000))).getFirst();
        assertThat(first.lat()).isEqualTo(12.95);
        assertThat(first.lon()).isEqualTo(77.60);
    }

    @Test
    void zeroLengthSpanStillMovesTimeForward() {
        List<List<Double>> repeated = List.of(List.of(77.6, 12.95), List.of(77.6, 12.95), List.of(77.61, 12.95));
        List<TimedPoint> timed = RouteTimes.timed(repeated, List.of(List.of(0, 1, 5_000), List.of(1, 2, 60_000)));
        assertThat(timed).extracting(TimedPoint::seconds).containsExactly(0.0, 5.0, 65.0);
    }
}
