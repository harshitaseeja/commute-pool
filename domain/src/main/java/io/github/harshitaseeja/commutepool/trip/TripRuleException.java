package io.github.harshitaseeja.commutepool.trip;

/**
 * A live-trip action that the trip's state doesn't allow right now: starting outside the start
 * window, boarding before the start, a no-show before the grace period is over. The request was
 * well formed; it may succeed later, or never.
 */
public class TripRuleException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TripRuleException(String message) {
        super(message);
    }
}
