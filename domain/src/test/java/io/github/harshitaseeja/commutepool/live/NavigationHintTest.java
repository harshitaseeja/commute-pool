package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.testing.TestTrips;
import io.github.harshitaseeja.commutepool.trip.Route;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NavigationHintTest {

    private static final Route EAST = TestTrips.eastbound(1).route(); // a point every 50 m

    @Test
    void oneWaypointHalfwayAlongTheDriversRoute() {
        NavigationHint hint = NavigationHint.along(EAST, EAST.position(10), 10, 110);

        assertThat(hint.origin()).isEqualTo(EAST.position(10));
        assertThat(hint.waypoint()).isEqualTo(EAST.position(60));
        assertThat(hint.destination()).isEqualTo(EAST.position(110));
    }

    @Test
    void noWaypointWhenThePickupIsClose() {
        NavigationHint hint = NavigationHint.along(EAST, EAST.position(10), 10, 25);

        assertThat(hint.optionalWaypoint()).isEmpty();
    }

    @Test
    void refusesACarPastThePickup() {
        assertThatThrownBy(() -> NavigationHint.along(EAST, EAST.position(30), 30, 20))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
