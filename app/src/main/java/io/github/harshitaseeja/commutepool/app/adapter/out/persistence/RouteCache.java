package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.trip.Route;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Routes already loaded, by trip id, so search doesn't fetch the same ~13 KB of arrays from
 * Postgres on every search (ADR-0009). Safe because a published route never changes: bookings
 * refer to its point indices (ADR-0002), and there is no way to edit or re-publish a trip under
 * the same id with another route (TripIdInUseException). Bounded: the least recently used route
 * goes first.
 *
 * <p>Thread-safe with one lock. A cache hit is a map lookup, so even ~40k lookups a second (100
 * searches × ~400 trips) spend little time holding it.
 */
public final class RouteCache {

    /**
     * Heap held by one cached route, measured: 24,403 Tier B routes (~550 points each, stored as
     * primitive arrays) held 405 MB of arrays (experiment 003 §6, ADR-0009's update). Before
     * {@code Route} was made compact it was ~44 KB.
     */
    static final long BYTES_PER_ROUTE = 17_000;

    private final int capacity;
    private final Map<UUID, Route> routes;

    public RouteCache(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1: " + capacity);
        }
        this.capacity = capacity;
        this.routes = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, Route> eldest) {
                return size() > RouteCache.this.capacity;
            }
        });
    }

    /** A cache allowed {@code fraction} of a {@code maxHeapBytes} heap, at least one route. */
    public static RouteCache sizedFor(long maxHeapBytes, double fraction) {
        if (!(fraction > 0 && fraction < 1)) {
            throw new IllegalArgumentException("fraction must be in (0, 1): " + fraction);
        }
        return new RouteCache((int) Math.max(1, Math.min(Integer.MAX_VALUE, maxHeapBytes * fraction / BYTES_PER_ROUTE)));
    }

    int capacity() {
        return capacity;
    }

    Optional<Route> get(UUID tripId) {
        return Optional.ofNullable(routes.get(tripId));
    }

    void put(UUID tripId, Route route) {
        routes.put(tripId, route);
    }

    int size() {
        return routes.size();
    }
}
