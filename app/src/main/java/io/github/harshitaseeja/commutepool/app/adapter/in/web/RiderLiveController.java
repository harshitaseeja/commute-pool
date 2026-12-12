package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.WatchTrip;
import io.github.harshitaseeja.commutepool.live.Watcher;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.UUID;

/**
 * A rider watches the trip they booked, as server-sent events (framing §8.3, ADR-0010): one-way,
 * plain HTTP, reconnects built into every browser's {@code EventSource}.
 *
 * <p>{@code EventSource} can't send headers, so the rider id comes as a query parameter
 * (decisions log: no login in v1).
 */
@RestController
class RiderLiveController {

    /** No trip lasts longer: the stream ends by itself, and a client that's still there reconnects. */
    static final Duration STREAM_TIMEOUT = Duration.ofHours(3);

    private final WatchTrip watchTrip;
    private final LiveFeed feed;

    RiderLiveController(WatchTrip watchTrip, LiveFeed feed) {
        this.watchTrip = watchTrip;
        this.feed = feed;
    }

    /** The booking is checked before the stream opens, so a wrong one gets a plain 403/404. */
    @GetMapping(path = "/trips/{tripId}/bookings/{bookingId}/live", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter watch(@PathVariable UUID tripId, @PathVariable UUID bookingId, @RequestParam UUID riderId) {
        Watcher watcher = watchTrip.open(new TripId(tripId), new BookingId(bookingId), new RiderId(riderId));
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT.toMillis());
        new RiderStream(watchTrip, watcher, emitter).start(feed);
        return emitter;
    }
}
