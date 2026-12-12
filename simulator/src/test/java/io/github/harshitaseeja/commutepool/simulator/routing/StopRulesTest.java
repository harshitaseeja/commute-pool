package io.github.harshitaseeja.commutepool.simulator.routing;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StopRulesTest {

    /** ~20.6 m of longitude per step at 12.95° N. */
    private static final double STEP = 0.000190;
    private static final double METERS_PER_STEP = STEP * Math.toRadians(1) * 6_371_008.8 * Math.cos(Math.toRadians(12.95));

    /** Points every ~20 m east along latitude 12.95. */
    private static List<TimedPoint> road(int n) {
        return IntStream.range(0, n).mapToObj(i -> new TimedPoint(12.95, 77.60 + i * STEP, i)).toList();
    }

    /** Each output segment as [startMetres, endMetres, stopAllowed 1/0]. */
    private static List<double[]> segments(List<TimedPoint> points) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < points.size() - 1; i++) {
            double from = (points.get(i).lon() - 77.60) / STEP * METERS_PER_STEP;
            double to = (points.get(i + 1).lon() - 77.60) / STEP * METERS_PER_STEP;
            out.add(new double[]{from, to, points.get(i).stopAllowed() ? 1 : 0});
        }
        return out;
    }

    @Test
    void ordinaryRoadsAllowStops() {
        List<TimedPoint> out = StopRules.apply(road(5), List.of(List.of(0, 4, "road")), List.of(List.of(0, 4, "trunk")));

        assertThat(out).hasSize(5).allMatch(TimedPoint::stopAllowed);
    }

    @Test
    void aFlyoverAndFiftyMetresEitherSideAreNoStopAndNothingMore() {
        // a bridge over segments 10..12, i.e. from point 10 to point 13
        List<TimedPoint> out = StopRules.apply(road(25), List.of(List.of(10, 13, "bridge")), List.of());
        double bridgeFrom = 10 * METERS_PER_STEP;
        double bridgeTo = 13 * METERS_PER_STEP;

        for (double[] seg : segments(out)) {
            double middle = (seg[0] + seg[1]) / 2;
            boolean inBuffer = middle > bridgeFrom - StopRules.RAMP_METERS && middle < bridgeTo + StopRules.RAMP_METERS;
            assertThat(seg[2]).as("segment %.0f-%.0f m", seg[0], seg[1]).isEqualTo(inBuffer ? 0 : 1);
        }
    }

    @Test
    void aLongStraightBeforeAFlyoverKeepsItsStopsUpToTheBuffer() {
        // 500 m of straight road in one segment, then a 100 m bridge, then 500 m of road
        List<TimedPoint> points = List.of(new TimedPoint(12.95, 77.60, 0), new TimedPoint(12.95, 77.6046, 50),
                new TimedPoint(12.95, 77.6055, 60), new TimedPoint(12.95, 77.6101, 110));

        List<TimedPoint> out = StopRules.apply(points, List.of(List.of(1, 2, "bridge")), List.of());

        assertThat(out).hasSize(6); // a vertex added 50 m before the bridge and 50 m after it
        assertThat(out.get(0).stopAllowed()).as("most of the long approach").isTrue();
        assertThat(out.get(1).stopAllowed()).as("the last 50 m before").isFalse();
        assertThat(out.get(4).stopAllowed()).as("past the landing buffer").isTrue();
        double secondsAtCut = out.get(1).seconds();
        assertThat(secondsAtCut).as("time interpolated at the cut").isCloseTo(50 * (1 - 50 / 500.0), within(1.0));
    }

    @Test
    void tunnelsFerriesAndMotorwaysToo() {
        List<TimedPoint> tunnel = StopRules.apply(road(20), List.of(List.of(8, 9, "tunnel")), List.of());
        List<TimedPoint> ferry = StopRules.apply(road(20), List.of(List.of(8, 9, "ferry")), List.of());
        List<TimedPoint> motorway = StopRules.apply(road(20), List.of(), List.of(List.of(8, 9, "motorway")));

        for (List<TimedPoint> out : List.of(tunnel, ferry, motorway)) {
            assertThat(out.stream().filter(p -> !p.stopAllowed())).isNotEmpty();
            assertThat(out.getFirst().stopAllowed()).isTrue();
        }
    }
}
