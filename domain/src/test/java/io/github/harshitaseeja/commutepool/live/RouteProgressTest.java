package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteProgressTest {

    /** ~10.8 km east along latitude 12.95, a point every 50 m. */
    private static final Route EAST = TestTrips.eastbound(1).route();
    /** Long enough since the last fix for the car to be anywhere on the route. */
    private static final double AN_HOUR = 3_600;

    @Test
    void findsTheNearestPointAhead() {
        GeoPoint nearPoint40 = Distance.moved(EAST.position(40), 0, 20);

        assertThat(RouteProgress.advance(EAST, 0, nearPoint40, AN_HOUR)).isEqualTo(40);
    }

    @Test
    void neverGoesBackwards() {
        assertThat(RouteProgress.advance(EAST, 60, EAST.position(40), AN_HOUR)).isEqualTo(60);
    }

    @Test
    void anOffRouteFixKeepsTheLastProgress() {
        GeoPoint detour = Distance.moved(EAST.position(40), 0, RouteProgress.OFF_ROUTE_METERS + 50);

        assertThat(RouteProgress.advance(EAST, 30, detour, AN_HOUR)).isEqualTo(30);
    }

    @Test
    void aLongGpsGapStillCatchesUp() {
        int farAhead = EAST.lastIndex() - 5; // well past the 3 km look-ahead window

        assertThat(RouteProgress.advance(EAST, 0, EAST.position(farAhead), AN_HOUR)).isEqualTo(farAhead);
    }

    @Test
    void aRoutePassingTheSamePlaceTwicePrefersThePassJustAhead() {
        GeoPoint a = new GeoPoint(12.95, 77.60);
        GeoPoint b = new GeoPoint(12.95, 77.62);   // ~2.2 km east
        GeoPoint c = new GeoPoint(12.9501, 77.60); // and back, 11 m north of the way out
        Route uTurn = TestTrips.road(StopPolicy.ANYWHERE, a, b, c);
        int turn = indexNearest(uTurn, b);
        GeoPoint nearStartAgain = new GeoPoint(12.95005, 77.6005);

        int onTheWayOut = RouteProgress.advance(uTurn, 0, nearStartAgain, AN_HOUR);
        int onTheWayBack = RouteProgress.advance(uTurn, turn, nearStartAgain, AN_HOUR);

        assertThat(onTheWayOut).isLessThan(turn);
        assertThat(onTheWayBack).isGreaterThan(turn);
    }

    @Test
    void neverFurtherThanTheCarCouldHaveDriven() {
        // 10 s at 40 m/s plus 500 m slack: ~900 m. Point 60 is 3 km on; point 15 is 750 m.
        assertThat(RouteProgress.advance(EAST, 0, EAST.position(60), 10)).isZero();
        assertThat(RouteProgress.advance(EAST, 0, EAST.position(15), 10)).isEqualTo(15);
    }

    @Test
    void refusesAnIndexOffTheRoute() {
        assertThatThrownBy(() -> RouteProgress.advance(EAST, EAST.lastIndex() + 1, EAST.position(0), AN_HOUR))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static int indexNearest(Route route, GeoPoint p) {
        int best = 0;
        for (int i = 0; i <= route.lastIndex(); i++) {
            if (Distance.meters(route.position(i), p) < Distance.meters(route.position(best), p)) {
                best = i;
            }
        }
        return best;
    }
}
