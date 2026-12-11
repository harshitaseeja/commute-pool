package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.BookSeat;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;
import java.util.UUID;

/**
 * Riders book seats on a stretch of a trip, using the pickup and drop indices from a search
 * offer. {@code PUT} with a client-chosen booking id, so a retry can't book twice.
 *
 * <p>M0 has no login: the rider id comes in the body. The demo's per-visitor cap comes later
 * (framing §10).
 */
@RestController
class BookingController {

    record BookingRequest(UUID riderId, int pickupIndex, int dropIndex, int seats) {
        BookingRequest {
            Objects.requireNonNull(riderId, "riderId");
        }
    }

    record BookingResponse(UUID id, UUID tripId, UUID riderId, int pickupIndex, int dropIndex, int seats,
                           String status) {
        static BookingResponse of(TripId tripId, Booking b) {
            return new BookingResponse(b.id().value(), tripId.value(), b.riderId().value(), b.interval().fromIndex(),
                    b.interval().toIndex(), b.seats(), b.status().name());
        }
    }

    private final BookSeat bookSeat;

    BookingController(BookSeat bookSeat) {
        this.bookSeat = bookSeat;
    }

    @PutMapping("/trips/{tripId}/bookings/{bookingId}")
    ResponseEntity<BookingResponse> book(@PathVariable UUID tripId, @PathVariable UUID bookingId,
                                         @RequestBody BookingRequest request) {
        TripId trip = new TripId(tripId);
        BookSeat.Result result = bookSeat.book(new BookSeat.Command(trip, new BookingId(bookingId),
                new RiderId(request.riderId()), new SeatInterval(request.pickupIndex(), request.dropIndex()),
                request.seats()));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(BookingResponse.of(trip, result.booking()));
    }
}
