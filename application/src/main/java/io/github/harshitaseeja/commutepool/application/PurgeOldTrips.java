package io.github.harshitaseeja.commutepool.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Use case, run on a timer: delete trips that departed more than {@code keep} ago, with their
 * bookings. Nothing about a finished commute is kept longer than needed (framing §8.3, §12 DPDP),
 * and the demo's database stays the size of one "tomorrow" (framing §10).
 */
public final class PurgeOldTrips {

    /**
     * Trips deleted per statement, so one run never holds a long lock or a huge transaction: each
     * delete cascades to bookings and touches TOASTed routes and GiST indexes, and a free hosted
     * Postgres must finish it inside the 5 s statement timeout.
     */
    public static final int BATCH = 500;

    private final Trips trips;
    private final Duration keep;
    private final Clock clock;

    public PurgeOldTrips(Trips trips, Duration keep, Clock clock) {
        this.trips = Objects.requireNonNull(trips, "trips");
        this.keep = Objects.requireNonNull(keep, "keep");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (keep.isNegative()) {
            throw new IllegalArgumentException("keep must not be negative: " + keep);
        }
    }

    /** @return how many trips were deleted */
    public int run() {
        Instant cutoff = clock.instant().minus(keep);
        int total = 0;
        int deleted;
        do {
            deleted = trips.deleteDepartedBefore(cutoff, BATCH);
            total += deleted;
        } while (deleted == BATCH);
        return total;
    }
}
