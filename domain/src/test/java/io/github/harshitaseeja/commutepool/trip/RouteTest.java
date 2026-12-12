package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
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

    @Test
    void restoringFromArraysGivesTheSameRouteAsFromPointsAndCopiesThem() {
        Route original = TestTrips.road(p -> p.lon() < 77.65, TestTrips.WEST_END, TestTrips.EAST_END);
        int n = original.points().size();
        double[] lat = new double[n];
        double[] lon = new double[n];
        double[] offsets = new double[n];
        double[] times = new double[n];
        boolean[] stops = new boolean[n];
        for (int i = 0; i < n; i++) {
            RoutePoint p = original.point(i);
            lat[i] = p.point().lat();
            lon[i] = p.point().lon();
            offsets[i] = p.offsetMeters();
            times[i] = p.freeFlowSeconds();
            stops[i] = p.stoppable();
        }

        Route restored = Route.restore(lat, lon, offsets, times, stops);
        // The route must not share any of the caller's arrays.
        Arrays.fill(lat, 0);
        Arrays.fill(lon, 0);
        Arrays.fill(offsets, 0);
        Arrays.fill(times, 0);
        Arrays.fill(stops, true);

        assertThat(restored.points()).isEqualTo(original.points());
        assertThat(restored.points()).extracting(RoutePoint::stoppable).contains(true, false);
        assertThat(restored.geometry()).isEqualTo(original.geometry());
        for (int i = 0; i < n; i++) {
            assertThat(restored.position(i)).isEqualTo(original.point(i).point());
            assertThat(restored.stoppableAt(i)).isEqualTo(original.point(i).stoppable());
        }
    }

    @Test
    void restoringFromArraysChecksTheSameRulesAsFromPoints() {
        double[] two = {12.95, 12.96};
        double[] lon = {77.6, 77.6};
        double[] offsets = {0, 10};
        double[] times = {0, 1};
        boolean[] stops = {true, true};
        assertThat(Route.restore(two, lon, offsets, times, stops).lastIndex()).isEqualTo(1);

        assertRefused(two, lon, new double[] {0, 0}, times, stops, "offsets must increase");
        assertRefused(two, lon, offsets, new double[] {5, 1}, stops, "times must not decrease");
        assertRefused(two, lon, new double[] {0, Double.NaN}, times, stops, "finite offsets");
        assertRefused(two, lon, offsets, new double[] {0, Double.POSITIVE_INFINITY}, stops, "finite times");
        assertRefused(new double[] {95, 12.96}, lon, offsets, times, stops, "latitude in range");
        assertRefused(two, new double[] {77.6, 190}, offsets, times, stops, "longitude in range");
        assertRefused(new double[] {12.95}, new double[] {77.6}, new double[] {0}, new double[] {0}, new boolean[] {true},
                "at least two points");
        assertRefused(two, lon, offsets, times, new boolean[] {true}, "same lengths");
        assertRefused(two, lon, new double[] {0, 10, 20}, times, stops, "same lengths");
        double[] tooMany = new double[Route.MAX_POINTS + 1];
        assertRefused(tooMany, tooMany, tooMany, tooMany, new boolean[Route.MAX_POINTS + 1], "at most MAX_POINTS");
    }

    private static void assertRefused(double[] lat, double[] lon, double[] offsets, double[] times, boolean[] stops,
                                      String rule) {
        assertThatThrownBy(() -> Route.restore(lat, lon, offsets, times, stops)).as(rule)
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void thePointListsAreReadOnly() {
        Route route = TestTrips.routeOfPoints(3);
        assertThatThrownBy(() -> route.points().add(route.point(0))).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> route.geometry().set(0, route.position(1))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void noStopsOnASegmentTheRoadTagsForbid() {
        GeoPoint a = new GeoPoint(12.95, 77.600);
        GeoPoint b = new GeoPoint(12.95, 77.601); // ~108 m on
        GeoPoint c = new GeoPoint(12.95, 77.602); // the flyover is b -> c
        GeoPoint d = new GeoPoint(12.95, 77.603);
        Route route = Route.densify(java.util.List.of(new Vertex(a, 0), new Vertex(b, 10, false), new Vertex(c, 20),
                new Vertex(d, 30)), 50, StopPolicy.ANYWHERE);

        java.util.List<Boolean> stoppable = route.points().stream().map(RoutePoint::stoppable).toList();

        // ~108 m segments in 3 pieces each: a, 2 inside a->b | b (start of the flyover) | 2 inside b->c,
        // c (where it lands: still the flyover's end) | 2 inside c->d, d
        assertThat(stoppable).containsExactly(true, true, true, false, false, false, false, true, true, true);
    }

    @Test
    void aRepeatedVertexStartingAFlyoverStillForbidsTheStopThere() {
        GeoPoint a = new GeoPoint(12.95, 77.600);
        GeoPoint b = new GeoPoint(12.95, 77.601);
        Route route = Route.densify(java.util.List.of(new Vertex(a, 0), new Vertex(b, 10), new Vertex(b, 10, false),
                new Vertex(new GeoPoint(12.95, 77.602), 20)), 50, StopPolicy.ANYWHERE);

        RoutePoint atB = route.points().stream().filter(p -> p.point().equals(b)).findFirst().orElseThrow();
        assertThat(atB.stoppable()).isFalse();
    }
}
