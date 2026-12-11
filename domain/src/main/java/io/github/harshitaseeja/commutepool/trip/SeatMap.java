package io.github.harshitaseeja.commutepool.trip;

import java.time.Instant;
import java.util.Collection;
import java.util.Objects;

/**
 * How many seats are taken at each point of a trip's route, at one moment: a read-only snapshot.
 *
 * <p>A trip with 3 seats can carry far more than 3 riders, as long as no more than 3 are in the car
 * at any one point. So the question is never "how many bookings?" but "what is the busiest point
 * on the stretch I want?" (framing §7).
 *
 * <p>Built with a difference array: each booking adds its seats where it starts and removes them
 * where it ends, and a running sum gives the load at every point. That is O(bookings + points),
 * done once per search or booking, after which every question is a lookup.
 */
public final class SeatMap {

    private final int capacity;
    private final int[] load;

    private SeatMap(int capacity, int[] load) {
        this.capacity = capacity;
        this.load = load;
    }

    static SeatMap of(Collection<Booking> bookings, int pointCount, int capacity, Instant now) {
        int[] delta = new int[pointCount + 1];
        for (Booking b : bookings) {
            if (b.occupiesSeatAt(now)) {
                delta[b.interval().fromIndex()] += b.seats();
                delta[b.interval().toIndex()] -= b.seats();
            }
        }
        int[] load = new int[pointCount];
        int running = 0;
        for (int i = 0; i < pointCount; i++) {
            running += delta[i];
            load[i] = running;
        }
        return new SeatMap(capacity, load);
    }

    /** True if no point carries more than the car's capacity. */
    boolean withinCapacity() {
        for (int seatsTaken : load) {
            if (seatsTaken > capacity) {
                return false;
            }
        }
        return true;
    }

    /** Seats taken as the car leaves point {@code index}. */
    public int loadAt(int index) {
        return load[Objects.checkIndex(index, load.length)];
    }

    /** True if {@code seats} more riders can get in at point {@code index}. */
    public boolean hasRoomAt(int index, int seats) {
        return loadAt(index) + seats <= capacity;
    }

    /** The most seats taken at any single point of {@code interval}, which must lie on the route. */
    public int peakLoad(SeatInterval interval) {
        Objects.checkIndex(interval.toIndex(), load.length);
        int peak = 0;
        for (int i = interval.fromIndex(); i < interval.toIndex(); i++) {
            peak = Math.max(peak, load[i]);
        }
        return peak;
    }

    /** True if {@code seats} more seats fit over the whole of {@code interval}. */
    public boolean fits(SeatInterval interval, int seats) {
        return peakLoad(interval) + seats <= capacity;
    }

    /**
     * The furthest point a rider getting in at {@code pickupIndex} can ride to: the largest
     * {@code d} such that {@code [pickupIndex, d)} fits {@code seats}. Returns {@code pickupIndex}
     * itself when there is no room even at the pickup.
     */
    public int furthestDrop(int pickupIndex, int seats) {
        int i = Objects.checkIndex(pickupIndex, load.length);
        while (i < load.length - 1 && hasRoomAt(i, seats)) {
            i++;
        }
        return i;
    }
}
