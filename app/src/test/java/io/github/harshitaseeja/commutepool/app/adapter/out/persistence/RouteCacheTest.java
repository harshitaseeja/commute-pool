package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteCacheTest {

    private static final Route ROUTE = Route.densify(List.of(new Vertex(new GeoPoint(12.95, 77.60), 0),
            new Vertex(new GeoPoint(12.95, 77.61), 100)), 50, StopPolicy.ANYWHERE);

    @Test
    void keepsAtMostItsCapacityDroppingTheLeastRecentlyUsed() {
        RouteCache cache = new RouteCache(2);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        cache.put(a, ROUTE);
        cache.put(b, ROUTE);
        cache.get(a); // a is now the most recently used

        cache.put(c, ROUTE);

        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.get(a)).containsSame(ROUTE);
        assertThat(cache.get(b)).isEmpty();
        assertThat(cache.get(c)).containsSame(ROUTE);
    }

    @Test
    void sizedForAHeapGetsItsShareAtTheMeasuredSizePerRoute() {
        long fourGb = 4L << 30;
        assertThat(RouteCache.sizedFor(fourGb, 0.25).capacity()).isEqualTo((int) (fourGb * 0.25 / RouteCache.BYTES_PER_ROUTE));
        assertThat(RouteCache.sizedFor(1_000, 0.25).capacity()).as("never zero").isEqualTo(1);
        assertThatThrownBy(() -> RouteCache.sizedFor(fourGb, 1.0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesANonPositiveCapacity() {
        assertThatThrownBy(() -> new RouteCache(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
