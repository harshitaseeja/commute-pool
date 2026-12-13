package io.github.harshitaseeja.commutepool.geo;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PathSimplifierTest {

    private static final GeoPoint ORIGIN = new GeoPoint(12.95, 77.60);

    /** {@code n} points 50 m apart going east, then {@code n} going north: an L. */
    private static List<GeoPoint> lShape(int n) {
        List<GeoPoint> path = new ArrayList<>();
        GeoPoint p = ORIGIN;
        for (int i = 0; i < n; i++) {
            path.add(p);
            p = Distance.moved(p, Math.PI / 2, 50);
        }
        for (int i = 0; i <= n; i++) {
            path.add(p);
            p = Distance.moved(p, 0, 50);
        }
        return path;
    }

    @Test
    void aStraightRoadKeepsOnlyItsEnds() {
        List<GeoPoint> road = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            road.add(Distance.moved(ORIGIN, Math.PI / 2, i * 50.0));
        }
        assertThat(PathSimplifier.simplify(road, 5)).containsExactly(road.getFirst(), road.getLast());
    }

    @Test
    void aTurnKeepsTheCorner() {
        List<GeoPoint> path = lShape(20);
        assertThat(PathSimplifier.simplify(path, 5)).containsExactly(path.getFirst(), path.get(20), path.getLast());
    }

    /** {@code n} points 50 m apart going east, every other one {@code meters} north of the line. */
    private static List<GeoPoint> zigzag(int n, double meters) {
        List<GeoPoint> path = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            GeoPoint along = Distance.moved(ORIGIN, Math.PI / 2, i * 50.0);
            path.add(Distance.moved(along, 0, i % 2 == 0 ? 0 : meters));
        }
        return path;
    }

    @Test
    void everyDroppedPointIsWithinTheToleranceOfTheKeptLine() {
        // A zig-zag of 3 m: inside a 5 m tolerance it all goes, inside 1 m none of it does.
        assertThat(PathSimplifier.simplify(zigzag(40, 3), 5)).hasSize(2);
        assertThat(PathSimplifier.simplify(zigzag(40, 3), 1)).hasSize(40);
    }

    @Test
    void shortPathsComeBackAsTheyAre() {
        GeoPoint a = ORIGIN;
        GeoPoint b = Distance.moved(a, 0, 100);
        assertThat(PathSimplifier.simplify(List.of(a, b), 5)).containsExactly(a, b);
        assertThat(PathSimplifier.simplify(List.of(a), 5)).containsExactly(a);
    }

    @Test
    void aRouteAsLongAsRoutesGetKeepsEveryBendItNeeds() {
        assertThat(PathSimplifier.simplify(zigzag(10_000, 3), 1)).hasSize(10_000);
    }

    @Test
    void refusesANonsenseTolerance() {
        assertThatThrownBy(() -> PathSimplifier.simplify(lShape(3), -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PathSimplifier.simplify(lShape(3), Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
