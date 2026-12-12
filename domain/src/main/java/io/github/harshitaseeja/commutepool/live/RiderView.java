package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.trip.BookingStatus;

import java.time.Duration;
import java.time.Instant;

/**
 * Decides what a rider sees (framing §8.3, §8.4). One pure function of the trip's live state, the
 * rider's booking and the clock, so every rule is unit-tested and the fan-out code only delivers.
 */
public final class RiderView {

    /** After this long past the departure without a Start, riders see "Driver hasn't started yet". */
    public static final Duration LATE_START_NOTICE = Duration.ofMinutes(5);
    /** The coarse countdown's step: "~5 min", "~10 min", never minute by minute (ADR-0011). */
    public static final int COUNTDOWN_STEP_MINUTES = 5;
    /**
     * A rider who hasn't boarded stops seeing the car once it is this far past their pickup:
     * further than "at the pickup" (150 m) with GPS jitter, so a driver waiting at the curb
     * doesn't end it. Without it, anyone could book a far drop and follow the driver (review of M2).
     */
    public static final double PAST_PICKUP_METERS = 300;
    /** After the slowest possible drive, plus this, a trip is over whatever the last report said. */
    public static final Duration TRIP_OVER_SLACK = Duration.ofMinutes(30);

    private RiderView() {
    }

    /**
     * @param live   the trip's live state, or null if it hasn't started
     * @param latest the car's latest move as riders may see it (no position inside a privacy
     *               zone), or null if none yet
     */
    public static RiderUpdate render(Watcher watcher, LiveTrip live, LiveEvent.Moved latest, Instant now) {
        if (watcher.status() == BookingStatus.NO_SHOW) {
            return new RiderUpdate.Ended(RiderUpdate.Ended.Reason.NO_SHOW);
        }
        if (live == null) {
            return new RiderUpdate.NotStarted(watcher.departure(), now.isAfter(watcher.departure().plus(LATE_START_NOTICE)));
        }
        if (now.isAfter(tripOver(live))) {
            return new RiderUpdate.Ended(RiderUpdate.Ended.Reason.TRIP_OVER);
        }
        boolean boarded = watcher.status() == BookingStatus.BOARDED;
        // Ends judged only from positions this rider may see: ending on a hidden move would tell
        // a rider outside the car when it passed a point inside a privacy zone (ADR-0011). A
        // boarded rider is in the car and knows anyway, so their view ends at the drop wherever
        // it is (else a drop inside the driver's zone would never end it).
        boolean seen = latest != null && (boarded || latest.shownPosition().isPresent());
        if (seen && latest.progressIndex() >= watcher.interval().toIndex()) {
            return new RiderUpdate.Ended(RiderUpdate.Ended.Reason.DROPPED);
        }
        if (seen && !boarded && pastPickup(watcher, live, latest)) {
            return new RiderUpdate.Ended(RiderUpdate.Ended.Reason.PICKUP_MISSED);
        }
        if (latest == null || latest.shownPosition().isEmpty()) {
            // From the schedule, not from progress inside the zone: a countdown that ticked down
            // as the car moved would leak how far it drives inside the zone, the main input of
            // the attack that undoes privacy zones (Dhondt et al. 2022; ADR-0011).
            int nextStop = boarded ? watcher.interval().toIndex() : watcher.interval().fromIndex();
            return new RiderUpdate.Hidden(coarseMinutes(live.etaAt(nextStop, null), now), boarded);
        }
        return visible(watcher, live, latest, boarded);
    }

    private static RiderUpdate visible(Watcher watcher, LiveTrip live, LiveEvent.Moved latest, boolean boarded) {
        int pickup = watcher.interval().fromIndex();
        boolean approaching = !boarded && latest.progressIndex() <= pickup;
        Instant pickupEta = approaching ? live.etaAt(pickup, latest) : null;
        NavigationHint hint = approaching ? hint(live, latest, pickup) : null;
        return new RiderUpdate.Visible(latest.position(), latest.at(), pickupEta,
                live.etaAt(watcher.interval().toIndex(), latest), boarded, hint);
    }

    /** True if the car is clearly past the rider's pickup ({@link #PAST_PICKUP_METERS} beyond it). */
    public static boolean pastPickup(Watcher watcher, LiveTrip live, LiveEvent.Moved latest) {
        double pickup = live.route().point(watcher.interval().fromIndex()).offsetMeters();
        return live.route().point(latest.progressIndex()).offsetMeters() > pickup + PAST_PICKUP_METERS;
    }

    /** When the trip is over at the latest: the start, the slowest possible drive, and some slack. */
    static Instant tripOver(LiveTrip live) {
        double slowestSeconds = live.route().freeFlowSeconds() * TrafficModel.MAX_FACTOR;
        return live.startedAt().plusSeconds(Math.round(slowestSeconds)).plus(TRIP_OVER_SLACK);
    }

    /** The navigation hint, without its waypoint if that lies in a privacy zone (a loop past home). */
    private static NavigationHint hint(LiveTrip live, LiveEvent.Moved latest, int pickup) {
        NavigationHint hint = NavigationHint.along(live.route(), latest.position(), latest.progressIndex(), pickup);
        return hint.optionalWaypoint().filter(live::hides).isPresent() ? hint.withoutWaypoint() : hint;
    }

    /** Minutes until {@code eta}, rounded up to the next step, never below one step. */
    static int coarseMinutes(Instant eta, Instant now) {
        long seconds = Math.max(0, Duration.between(now, eta).toSeconds());
        long steps = Math.max(1, (seconds + COUNTDOWN_STEP_MINUTES * 60L - 1) / (COUNTDOWN_STEP_MINUTES * 60L));
        return (int) (steps * COUNTDOWN_STEP_MINUTES);
    }
}
