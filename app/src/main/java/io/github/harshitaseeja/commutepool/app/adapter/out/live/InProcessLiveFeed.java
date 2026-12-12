package io.github.harshitaseeja.commutepool.app.adapter.out.live;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * {@link LiveFeed} within one server: each event goes straight to the listeners of its trip, on
 * the publisher's thread. Listeners must not block (the SSE edge only drops the event into a
 * latest-wins slot). {@link RedisLiveFeed} uses one of these for its local delivery.
 */
public final class InProcessLiveFeed implements LiveFeed {

    private static final Logger log = LoggerFactory.getLogger(InProcessLiveFeed.class);

    private final Map<TripId, Set<Consumer<LiveEvent>>> listeners = new ConcurrentHashMap<>();

    @Override
    public void publish(LiveEvent event) {
        for (Consumer<LiveEvent> listener : listeners.getOrDefault(event.tripId(), Set.of())) {
            try {
                listener.accept(event);
            } catch (RuntimeException e) {
                log.warn("A live listener failed on {}", event, e); // one broken watcher can't stop the others
            }
        }
    }

    @Override
    public Subscription subscribe(TripId trip, Consumer<LiveEvent> listener) {
        // Added inside compute, so it can't land in a set that unsubscribe is removing.
        listeners.compute(trip, (t, set) -> {
            Set<Consumer<LiveEvent>> live = set == null ? ConcurrentHashMap.newKeySet() : set;
            live.add(listener);
            return live;
        });
        return () -> unsubscribe(trip, listener);
    }

    /** True if some listener on this server watches {@code trip}. */
    public boolean watched(TripId trip) {
        return listeners.containsKey(trip);
    }

    private void unsubscribe(TripId trip, Consumer<LiveEvent> listener) {
        // Remove the trip's set when it empties, atomically with the removal, so the map doesn't
        // grow with every trip ever watched.
        listeners.computeIfPresent(trip, (t, set) -> {
            set.remove(listener);
            return set.isEmpty() ? null : set;
        });
    }
}
