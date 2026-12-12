package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;

/** A rider asked to watch a trip through a booking that isn't theirs. */
public class NotYourBookingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public NotYourBookingException(BookingId booking, RiderId rider) {
        super("booking " + booking.value() + " is not rider " + rider.value() + "'s");
    }
}
