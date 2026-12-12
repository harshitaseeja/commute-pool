package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.WatchTrip;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.RiderUpdate;
import io.github.harshitaseeja.commutepool.live.Watcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One rider's server-sent event stream (ADR-0010). Feed events only change state here and wake
 * the stream's own virtual thread, which renders and sends: a slow or stalled rider never holds
 * up the feed, the driver's report, or other riders. Moves are latest-wins: a rider who falls
 * behind skips straight to where the car is now.
 *
 * <p>The thread also wakes every {@link #REFRESH} with no event, so time-based states move on
 * ("hasn't started yet" after 5 minutes, the coarse countdown), and sends a heartbeat comment if
 * nothing changed. Heartbeats come only from the timer: one per hidden move would tell the rider
 * when the car reports from inside a privacy zone.
 *
 * <p>Any failure ends the stream with an error, so the rider's {@code EventSource} reconnects
 * instead of holding a silent connection (review of M2).
 */
final class RiderStream implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(RiderStream.class);

    static final Duration REFRESH = Duration.ofSeconds(20);

    private final WatchTrip watchTrip;
    private final SseEmitter emitter;
    private final AtomicReference<Watcher> watcher;
    private final AtomicReference<LiveEvent.Moved> latestMove = new AtomicReference<>();
    private final Semaphore wake = new Semaphore(0);
    private volatile boolean closed;
    private LiveFeed.Subscription subscription;
    private RiderUpdateJson lastSent;

    RiderStream(WatchTrip watchTrip, Watcher watcher, SseEmitter emitter) {
        this.watchTrip = Objects.requireNonNull(watchTrip, "watchTrip");
        this.watcher = new AtomicReference<>(Objects.requireNonNull(watcher, "watcher"));
        this.emitter = Objects.requireNonNull(emitter, "emitter");
    }

    /** Subscribes, then starts the stream's thread. */
    void start(LiveFeed feed) {
        subscription = feed.subscribe(watcher.get().tripId(), this::onEvent);
        emitter.onCompletion(this::close);
        emitter.onTimeout(this::close);
        emitter.onError(e -> close());
        Thread.ofVirtual().name("rider-stream-" + watcher.get().bookingId().value()).start(this);
    }

    /** Called on the feed's thread: must not block. */
    void onEvent(LiveEvent event) {
        watcher.updateAndGet(w -> w.after(event));
        if (event instanceof LiveEvent.Moved moved) {
            latestMove.accumulateAndGet(moved, (old, now) -> old == null || now.at().isAfter(old.at()) ? now : old);
        }
        wake.release();
    }

    @Override
    public void run() {
        try {
            send(watchTrip.current(watcher.get()), false);
            while (!closed && !lastSent.last()) {
                boolean timedOut = !wake.tryAcquire(REFRESH.toMillis(), TimeUnit.MILLISECONDS);
                wake.drainPermits();
                send(render(), timedOut);
            }
            emitter.complete();
        } catch (IOException e) {
            log.debug("Rider stream closed: {}", e.toString()); // the rider went away
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("Rider stream for booking {} failed", watcher.get().bookingId().value(), e);
            completeWithError(e);
        } finally {
            close();
        }
    }

    private RiderUpdate render() {
        LiveEvent.Moved moved = latestMove.get();
        if (moved == null) {
            return watchTrip.current(watcher.get());
        }
        Watcher seen = watcher.get();
        WatchTrip.View view = watchTrip.after(seen, moved);
        // Keep a status read from the database, unless an event changed the watcher meanwhile:
        // then the event is newer, and the next render looks again.
        watcher.compareAndSet(seen, view.watcher());
        return view.update();
    }

    /** Sends the update if it changed; else, on a timer wake only, a heartbeat comment. */
    private void send(RiderUpdate update, boolean heartbeat) throws IOException {
        RiderUpdateJson json = RiderUpdateJson.of(update);
        if (json.equals(lastSent)) {
            if (heartbeat) {
                emitter.send(SseEmitter.event().comment("still here"));
            }
            return;
        }
        emitter.send(SseEmitter.event().name("update").data(json));
        lastSent = json;
    }

    private void completeWithError(RuntimeException e) {
        try {
            emitter.completeWithError(e);
        } catch (RuntimeException alreadyDone) {
            log.debug("Emitter already completed", alreadyDone);
        }
    }

    private void close() {
        closed = true;
        if (subscription != null) {
            subscription.close();
        }
        wake.release();
    }
}
