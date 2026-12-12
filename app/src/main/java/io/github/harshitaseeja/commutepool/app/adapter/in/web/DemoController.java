package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.ReplayTrip;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;
import java.util.UUID;

/**
 * The demo's "watch a trip" (framing §10): replays the visitor's booked trip now, sped up, on a
 * copy they then watch like any rider ({@code GET /trips/{copy}/bookings/{booking}/live}). Only
 * there when replays are switched on.
 */
@RestController
@ConditionalOnProperty(name = "commute-pool.demo.replays.enabled", havingValue = "true")
class DemoController {

    record ReplayRequest(UUID riderId, UUID tripId, UUID bookingId) {
        ReplayRequest {
            Objects.requireNonNull(riderId, "riderId");
            Objects.requireNonNull(tripId, "tripId");
            Objects.requireNonNull(bookingId, "bookingId");
        }
    }

    /** The copy to watch, with the visitor's PIN on it (the bot driver enters it at the pickup). */
    record ReplayResponse(UUID tripId, UUID bookingId, String pin) {
    }

    private final ReplayTrip replayTrip;

    DemoController(ReplayTrip replayTrip) {
        this.replayTrip = replayTrip;
    }

    @PostMapping("/demo/replays")
    @ResponseStatus(HttpStatus.CREATED)
    ReplayResponse replay(@RequestBody ReplayRequest request) {
        ReplayTrip.Started started = replayTrip.start(new TripId(request.tripId()), new BookingId(request.bookingId()),
                new RiderId(request.riderId()));
        return new ReplayResponse(started.tripId().value(), started.bookingId().value(), started.pin().digits());
    }
}
