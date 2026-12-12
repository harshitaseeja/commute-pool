package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.trip.Trip;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Use case, run every minute: remind drivers whose trip is past its departure and not started
 * (framing §8.4). Once per trip, by whichever server marks it first. Riders don't need a job:
 * {@link io.github.harshitaseeja.commutepool.live.RiderView} shows "hasn't started yet" by itself.
 */
public final class RemindLateDrivers {

    /** Reminders sent per run, so a backlog can't make one run take minutes. */
    public static final int BATCH = 500;

    private final LateStarts lateStarts;
    private final Notifications notifications;
    private final Clock clock;

    public RemindLateDrivers(LateStarts lateStarts, Notifications notifications, Clock clock) {
        this.lateStarts = Objects.requireNonNull(lateStarts, "lateStarts");
        this.notifications = Objects.requireNonNull(notifications, "notifications");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Trips that departed up to {@link Trip#LATEST_START} ago: after that they can't start, so a
     * reminder would be noise.
     *
     * @return how many reminders were sent
     */
    public int run() {
        Instant now = clock.instant();
        int sent = 0;
        for (LateStarts.LateStart late : lateStarts.dueForReminder(now.minus(Trip.LATEST_START), now, BATCH)) {
            if (lateStarts.markReminded(late.trip())) {
                notifications.remindToStart(late.driver(), late.trip(), late.departure());
                sent++;
            }
        }
        return sent;
    }
}
