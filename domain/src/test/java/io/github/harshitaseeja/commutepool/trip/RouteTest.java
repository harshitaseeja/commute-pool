package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class RouteTest {

    private static final GeoPoint WEST = new GeoPoint(12.95, 77.60);
    private static final GeoPoint MIDDLE = new GeoPoint(12.95, 77.61);
    private static final GeoPoint EAST = new GeoPoint(12.95, 77.62);

    private static Route route(double spacing, Vertex... vertices) {
        return Route.densify(List.of(vertices), spacing, StopPolicy.ANYWHERE);
    }

    @Test
    void offsetsAddUpAlongTheRoute() {
        Route route = route(1_000, new Vertex(WEST, 0), new Vertex(MIDDLE, 100), new Vertex(EAST, 250));

        double expected = Distance.meters(WEST, MIDDLE) + Distance.meters(MIDDLE, EAST);
        assertThat(route.lengthMeters()).isCloseTo(expected, within(1e-6));
        assertThat(route.freeFlowSeconds()).isEqualTo(250.0);
    }

    @Test
    void densifiesSoNeighboursAreNeverFurtherApartThanTheSpacing() {
        Route route = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));

        List<RoutePoint> points = route.points();
        for (int i = 1; i < points.size(); i++) {
            double gap = points.get(i).offsetMeters() - points.get(i - 1).offsetMeters();
            assertThat(gap).isPositive().isLessThanOrEqualTo(50.0);
        }
        assertThat(points.getFirst().point()).isEqualTo(WEST);
        assertThat(points.getLast().point()).isEqualTo(EAST);
    }

    @Test
    void indicesCountUpFromZero() {
        Route route = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));
        for (int i = 0; i < route.points().size(); i++) {
            assertThat(route.point(i).index()).isEqualTo(i);
        }
        assertThat(route.lastIndex()).isEqualTo(route.points().size() - 1);
    }

    @Test
    void interpolatesTimesInProportionToDistance() {
        Route route = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));

        for (RoutePoint p : route.points()) {
            double fraction = p.offsetMeters() / route.lengthMeters();
            assertThat(p.freeFlowSeconds()).isCloseTo(200.0 * fraction, within(1e-6));
        }
    }

    @Test
    void repeatedVertexAddsNoPoint() {
        // Routing engines can repeat a vertex (e.g. where two ways meet). It must not create two
        // points at the same offset. Segments are ~1.08 km, so a 2 km spacing adds no extra points.
        Route route = route(2_000, new Vertex(WEST, 0), new Vertex(MIDDLE, 100), new Vertex(MIDDLE, 100),
                new Vertex(EAST, 200));

        assertThat(route.points()).hasSize(3);
        for (int i = 1; i < route.points().size(); i++) {
            assertThat(route.point(i).offsetMeters()).isGreaterThan(route.point(i - 1).offsetMeters());
        }
    }

    @Test
    void asksTheStopPolicyOncePerPointAndStoresTheAnswer() {
        StopPolicy westHalfOnly = point -> point.lon() < 77.61;
        Route route = Route.densify(List.of(new Vertex(WEST, 0), new Vertex(EAST, 200)), 50, westHalfOnly);

        for (RoutePoint p : route.points()) {
            assertThat(p.stoppable()).isEqualTo(p.point().lon() < 77.61);
        }
    }

    @Test
    void canServeOnlyStretchesOnTheRouteBetweenStoppablePoints() {
        StopPolicy notTheMiddle = point -> !point.equals(MIDDLE);
        Route route = Route.densify(List.of(new Vertex(WEST, 0), new Vertex(MIDDLE, 100), new Vertex(EAST, 200)),
                2_000, notTheMiddle); // segments are ~1.08 km, so no extra points

        assertThat(route.canServe(new SeatInterval(0, 2))).isTrue();
        assertThat(route.canServe(new SeatInterval(0, 1))).isFalse(); // ends at the middle
        assertThat(route.canServe(new SeatInterval(0, 3))).isFalse(); // past the end
    }

    @Test
    void rejectsBadInput() {
        assertThatThrownBy(() -> route(50, new Vertex(WEST, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> route(50, new Vertex(WEST, 10), new Vertex(EAST, 5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> route(50, new Vertex(WEST, 0), new Vertex(WEST, 5)))
                .as("all vertices in one place").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> route(Double.NaN, new Vertex(WEST, 0), new Vertex(EAST, 5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> route(0, new Vertex(WEST, 0), new Vertex(EAST, 5)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesSpacingsThatWouldExplodeTheRoute() {
        // ~2.2 km at 1e-9 m spacing would be trillions of points and run out of memory.
        assertThatThrownBy(() -> route(1e-9, new Vertex(WEST, 0), new Vertex(EAST, 5)))
                .isInstanceOf(IllegalArgumentException.class);
        // 1 m spacing over ~2.2 km is fine; over ~1,100 km it would be over the point limit.
        assertThat(route(Route.MIN_SPACING_METERS, new Vertex(WEST, 0), new Vertex(EAST, 5)).points())
                .hasSizeLessThan(Route.MAX_POINTS);
        assertThatThrownBy(() -> route(Route.MIN_SPACING_METERS, new Vertex(WEST, 0),
                new Vertex(new GeoPoint(22.95, 77.62), 5))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void geometryListsThePointsInOrder() {
        Route route = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));
        assertThat(route.geometry()).containsExactlyElementsOf(route.points().stream().map(RoutePoint::point).toList());
    }

    @Test
    void vertexRejectsImpossibleTimes() {
        assertThatThrownBy(() -> new Vertex(WEST, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Vertex(WEST, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Vertex(WEST, Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void restoreGivesBackTheSameRoute() {
        Route original = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));

        Route restored = Route.restore(original.points());

        assertThat(restored.points()).isEqualTo(original.points());
        assertThat(restored.lengthMeters()).isEqualTo(original.lengthMeters());
    }

    @Test
    void restoreRejectsDamagedPoints() {
        RoutePoint a = new RoutePoint(0, WEST, 0, 0, true);
        RoutePoint b = new RoutePoint(1, EAST, 100, 10, true);
        assertThatThrownBy(() -> Route.restore(List.of(a))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Route.restore(List.of(b, a))).as("indices out of order")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Route.restore(List.of(a, new RoutePoint(1, EAST, 0, 10, true))))
                .as("offset does not increase").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Route.restore(List.of(new RoutePoint(0, WEST, 0, 20, true), b)))
                .as("time goes backwards").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Route.restore(List.of(a, new RoutePoint(1, EAST, Double.NaN, 10, true))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pointsCannotBeModified() {
        Route route = route(50, new Vertex(WEST, 0), new Vertex(EAST, 200));
        assertThatThrownBy(() -> route.points().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
