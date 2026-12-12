package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.matching.PickupWindow;

import java.util.Objects;

/**
 * The trips a search needs from the store (ADR-0007): the route passes through the pickup area
 * and through the drop area, and the car could be somewhere on its route at some moment in the
 * pickup window.
 *
 * <p>Built from the matcher's own necessary conditions ({@code RideQuery.pickupArea},
 * {@code TripMatcher.searchBounds}, {@code RideQuery.pickupWindow}), so a trip outside it can never
 * be offered. A store may return
 * extra trips (the matcher rejects them) but never leave one out.
 */
public record TripFilter(Circle pickupArea, Circle dropArea, PickupWindow window) {

    public TripFilter {
        Objects.requireNonNull(pickupArea, "pickupArea");
        Objects.requireNonNull(dropArea, "dropArea");
        Objects.requireNonNull(window, "window");
        if (window.isEmpty()) {
            throw new IllegalArgumentException("empty pickup window: " + window);
        }
    }
}
