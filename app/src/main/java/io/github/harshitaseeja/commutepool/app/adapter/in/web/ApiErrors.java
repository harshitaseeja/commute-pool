package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.BookingIdInUseException;
import io.github.harshitaseeja.commutepool.application.PickupPassedException;
import io.github.harshitaseeja.commutepool.application.TripBusyException;
import io.github.harshitaseeja.commutepool.application.TripIdInUseException;
import io.github.harshitaseeja.commutepool.application.TripNotFoundException;
import io.github.harshitaseeja.commutepool.trip.NoSeatsLeftException;
import io.github.harshitaseeja.commutepool.trip.RiderAlreadyBookedException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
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
    ResponseEntity<ProblemDetail> busy(TripBusyException e) {
        return retryShortly("Trip busy", "Too many bookings for this trip at once; retry.");
    }

    /**
     * The store can't be reached right now: every connection stayed busy for the pool's wait, or
     * the database is down. Spring's storage-neutral type, so this class doesn't know it's JDBC.
     */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> overloaded(DataAccessResourceFailureException e) {
        return retryShortly("Busy", "The service is busy; retry.");
    }

    /** A query ran past the statement timeout: the database is overloaded (or search is too slow). */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> tooSlow(QueryTimeoutException e) {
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
