package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.BookingId;

import java.io.Serial;

/** The client chose a booking id that already belongs to a different booking. "409 Conflict". */
public final class BookingIdInUseException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public BookingIdInUseException(BookingId id) {
        super("booking id " + id.value() + " is already used for a different booking; choose a new one");
    }
}
