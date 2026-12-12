package io.github.harshitaseeja.commutepool.trip;

/** The driver entered a PIN that isn't the rider's. Just rejected; no lockout in v1 (framing §8.4). */
public class WrongPinException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WrongPinException(BookingId booking) {
        super("wrong PIN for booking " + booking.value());
    }
}
