package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.BookingLimitReachedException;
import io.github.harshitaseeja.commutepool.application.ReplayBusyException;
import io.github.harshitaseeja.commutepool.application.NotYourBookingException;
import io.github.harshitaseeja.commutepool.application.PickupPassedException;
import io.github.harshitaseeja.commutepool.application.SearchTooSlowException;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.TripIdInUseException;
import io.github.harshitaseeja.commutepool.application.TripNotFoundException;
import io.github.harshitaseeja.commutepool.trip.BookingNotFoundException;
import io.github.harshitaseeja.commutepool.trip.NoSeatsLeftException;
import io.github.harshitaseeja.commutepool.trip.NotTheDriverException;
import io.github.harshitaseeja.commutepool.trip.RiderAlreadyBookedException;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;
import io.github.harshitaseeja.commutepool.trip.WrongPinException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns domain and application exceptions into HTTP problem responses (RFC 9457
 * {@code application/problem+json}). Malformed requests (bad JSON, missing parameters) are
 * handled by the Spring base class the same way.
 */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler
    ProblemDetail tripNotFound(TripNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Trip not found", e.getMessage());
    }

    /** Someone took the seats between search and booking: search again. */
    @ExceptionHandler
    ProblemDetail noSeatsLeft(NoSeatsLeftException e) {
        return problem(HttpStatus.CONFLICT, "No seats left", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail alreadyBooked(RiderAlreadyBookedException e) {
        return problem(HttpStatus.CONFLICT, "Already booked", e.getMessage());
    }

    /**
     * Another rider's booking looks exactly like no booking: a 403 would tell a stranger which
     * booking ids exist (review of M2).
     */
    @ExceptionHandler({BookingNotFoundException.class, NotYourBookingException.class})
    ProblemDetail bookingNotFound(RuntimeException e) {
        return problem(HttpStatus.NOT_FOUND, "Booking not found", "No such booking for this rider.");
    }

    /** A driver-only action by someone else. */
    @ExceptionHandler
    ProblemDetail notTheDriver(NotTheDriverException e) {
        return problem(HttpStatus.FORBIDDEN, "Not your trip", e.getMessage());
    }

    /** Well formed, but the trip's state doesn't allow it now: not started, grace not over… */
    @ExceptionHandler
    ProblemDetail notNow(TripRuleException e) {
        return problem(HttpStatus.CONFLICT, "Not allowed now", e.getMessage());
    }

    /** The driver typed a PIN that isn't the rider's: they can ask again and retype. */
    @ExceptionHandler
    ProblemDetail wrongPin(WrongPinException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Wrong PIN", e.getMessage());
    }

    /** The demo's per-visitor cap (framing §10). */
    @ExceptionHandler
    ProblemDetail bookingLimit(BookingLimitReachedException e) {
        return problem(HttpStatus.CONFLICT, "Booking limit reached", e.getMessage());
    }

    /** Too many demo replays at once, or one already running for this visitor. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> replayBusy(ReplayBusyException e) {
        return retryShortly("Replays busy", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail pickupPassed(PickupPassedException e) {
        return problem(HttpStatus.CONFLICT, "Pickup already passed", e.getMessage());
    }

    /** The client reused an id for something different; a plain retry would have matched. */
    @ExceptionHandler({TripIdInUseException.class, BookingIdInUseException.class})
    ProblemDetail idInUse(RuntimeException e) {
        return problem(HttpStatus.CONFLICT, "Id already in use", e.getMessage());
    }

    /**
     * Domain validation of what the client sent: an impossible stretch, seats, coordinates…
     * Stored data that breaks a rule is a CorruptTripException (an IllegalStateException): a 500,
     * never a 400.
     */
    @ExceptionHandler
    ProblemDetail invalid(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    /** The trip stayed locked by other bookings for longer than lock_timeout: retry shortly. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> tripBusy(TripBusyException e) {
        return retryShortly("Trip busy", "Too many bookings for this trip at once; retry.");
    }

    /**
     * The service is too busy for this request right now; it may succeed in a moment:
     * <ul>
     *   <li>{@link DataAccessResourceFailureException}: every connection stayed busy for the pool's
     *       wait, or the database is down (Spring's storage-neutral type, so this class doesn't know
     *       it's JDBC);</li>
     *   <li>{@link QueryTimeoutException}: a query ran past the statement timeout;</li>
     *   <li>{@link InvocationRejectedException}: too many searches already running
     *       ({@code @ConcurrencyLimit}), shed early (ADR-0007).</li>
     * </ul>
     */
    @ExceptionHandler({DataAccessResourceFailureException.class, QueryTimeoutException.class,
            InvocationRejectedException.class})
    ResponseEntity<ProblemDetail> busy(RuntimeException e) {
        return retryShortly("Busy", "The service is busy; retry.");
    }

    /**
     * Logged, unlike the others: a search that is heavy by nature (few offers, so every candidate
     * is loaded) may run out of time on every retry, and the log is how we would notice.
     */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> searchTooSlow(SearchTooSlowException e) {
        log.warn("Search gave up: {}", e.getMessage());
        return retryShortly("Busy", "The service is busy; retry.");
    }

    private static ResponseEntity<ProblemDetail> retryShortly(String title, String detail) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, title, detail));
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
