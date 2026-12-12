package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.trip.TripId;

import java.util.function.Consumer;

/**
 * Port: fans live events out to whoever watches the trip, on this server or another (ADR-0010).
 * At most once: a watcher that misses an event catches up with the next, ~10 s later, since every
 * event carries the whole state a rider needs.
 */
public interface LiveFeed {

    void publish(LiveEvent event);

    /**
     * Calls {@code listener} for every later event of {@code trip} until the subscription is
     * closed. The listener must not block: it runs on the publisher's thread or the feed's.
     */
    Subscription subscribe(TripId trip, Consumer<LiveEvent> listener);

    /** Stops the listener; closing twice is fine. */
    interface Subscription extends AutoCloseable {
        @Override
        void close();
    }
}
