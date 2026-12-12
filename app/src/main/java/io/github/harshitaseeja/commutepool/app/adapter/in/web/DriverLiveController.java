package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.ReportPosition;
import io.github.harshitaseeja.commutepool.application.RiderBoarding;
import io.github.harshitaseeja.commutepool.application.StartTrip;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Booking;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripPin;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What the driver's app does during a trip (framing §5, §8): start, report the car's position,
 * and at each pickup arrive, board the rider with their PIN, or mark a no-show.
 *
 * <p>No login in v1 (decisions log): the driver's id comes in {@code X-Driver-Id}, and the trip
 * checks it is theirs.
 */
@RestController
class DriverLiveController {

    static final String DRIVER_HEADER = "X-Driver-Id";

    record StartResponse(UUID tripId, Instant startedAt, boolean started) {
    }

    /** One GPS fix. {@code accuracyMeters} is the phone's own error estimate, if it gives one. */
    record PositionRequest(double lat, double lon, Instant at, Double accuracyMeters) {
        PositionRequest {
            Objects.requireNonNull(at, "at");
        }
    }

    record PositionResponse(boolean accepted, int progressIndex, boolean hidden) {
    }

    record PinRequest(String pin) {
        PinRequest {
            Objects.requireNonNull(pin, "pin");
        }
    }

    /** A booking as the driver sees it: stop numbers, never its PIN, which only the rider knows. */
    record DriverBookingResponse(UUID id, UUID tripId, int pickupIndex, int dropIndex, int seats, String status,
                                 Instant driverArrivedAt) {
        static DriverBookingResponse of(StopNumbers numbers, TripId tripId, Booking b) {
            return new DriverBookingResponse(b.id().value(), tripId.value(), numbers.toPublic(tripId, b.interval().fromIndex()),
                    numbers.toPublic(tripId, b.interval().toIndex()), b.seats(), b.status().name(),
                    b.driverArrivedAt().orElse(null));
        }
    }

    private final StartTrip startTrip;
    private final ReportPosition reportPosition;
    private final RiderBoarding boarding;
    private final StopNumbers stopNumbers;

    DriverLiveController(StartTrip startTrip, ReportPosition reportPosition, RiderBoarding boarding,
                         StopNumbers stopNumbers) {
        this.startTrip = startTrip;
        this.reportPosition = reportPosition;
        this.boarding = boarding;
        this.stopNumbers = stopNumbers;
    }

    @PostMapping("/trips/{tripId}/start")
    StartResponse start(@PathVariable UUID tripId, @RequestHeader(DRIVER_HEADER) UUID driverId) {
        StartTrip.Result result = startTrip.start(new TripId(tripId), new DriverId(driverId));
        return new StartResponse(tripId, result.startedAt(), result.started());
    }

    /** 202: the report was taken; {@code accepted} says whether it was new enough to use. */
    @PostMapping("/trips/{tripId}/positions")
    ResponseEntity<PositionResponse> report(@PathVariable UUID tripId, @RequestHeader(DRIVER_HEADER) UUID driverId,
                                            @RequestBody PositionRequest request) {
        double accuracy = request.accuracyMeters() == null ? 0 : request.accuracyMeters();
        ReportPosition.Result result = reportPosition.report(new TripId(tripId), new DriverId(driverId),
                new GeoPoint(request.lat(), request.lon()), request.at(), accuracy);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new PositionResponse(result.accepted(), result.progressIndex(), result.hidden()));
    }

    @PostMapping("/trips/{tripId}/bookings/{bookingId}/arrived")
    DriverBookingResponse arrived(@PathVariable UUID tripId, @PathVariable UUID bookingId,
                                  @RequestHeader(DRIVER_HEADER) UUID driverId) {
        TripId trip = new TripId(tripId);
        return DriverBookingResponse.of(stopNumbers, trip, boarding.arrived(trip, new BookingId(bookingId), new DriverId(driverId)));
    }

    @PostMapping("/trips/{tripId}/bookings/{bookingId}/board")
    DriverBookingResponse board(@PathVariable UUID tripId, @PathVariable UUID bookingId,
                                @RequestHeader(DRIVER_HEADER) UUID driverId, @RequestBody PinRequest request) {
        TripId trip = new TripId(tripId);
        return DriverBookingResponse.of(stopNumbers, trip, boarding.board(trip, new BookingId(bookingId), new DriverId(driverId),
                new TripPin(request.pin())));
    }

    @PostMapping("/trips/{tripId}/bookings/{bookingId}/no-show")
    DriverBookingResponse noShow(@PathVariable UUID tripId, @PathVariable UUID bookingId,
                                 @RequestHeader(DRIVER_HEADER) UUID driverId) {
        TripId trip = new TripId(tripId);
        return DriverBookingResponse.of(stopNumbers, trip, boarding.noShow(trip, new BookingId(bookingId), new DriverId(driverId)));
    }
}
