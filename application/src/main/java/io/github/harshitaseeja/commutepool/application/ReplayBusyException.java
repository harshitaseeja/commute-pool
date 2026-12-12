package io.github.harshitaseeja.commutepool.application;

/** Too many demo replays are running, or this rider already has one: try again shortly. */
public class ReplayBusyException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ReplayBusyException(String message) {
        super(message);
    }
}
