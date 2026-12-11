package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.Trip;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.harshitaseeja.commutepool.testing.TestTrips.eastbound;
import static org.assertj.core.api.Assertions.assertThat;

class ShortestWalkPickupTest {

    private static final GeoPoint HOME = new GeoPoint(12.951, 77.62);
    private static final GeoPoint OFFICE = new GeoPoint(12.951, 77.69);
    private static final Instant NOW = Instant.parse("2026-12-14T00:00:00Z");
    private static final Instant LEAVE_0832 = Instant.parse("2026-12-14T03:02:00Z");
    private static final Trip TRIP = eastbound(3);
    private static final DriverSchedule SCHEDULE = DriverSchedule.of(TRIP, TrafficModel.EMPTY_ROADS);

    /** Every route point within 1 km of HOME by straight line, nearest first. */
    private static List<PickupCandidate> candidates() {
        return TRIP.route().points().stream()
                .map(p -> new PickupCandidate(p, Distance.meters(HOME, p.point())))
                .filter(c -> c.straightLineMeters() <= 1_000)
                .sorted(Comparator.comparingDouble(PickupCandidate::straightLineMeters))
                .toList();
    }

    private static PickupSearch search(WalkingDistance walking, Instant leave) {
        return new PickupSearch(new RideQuery(HOME, OFFICE, leave, SearchSettings.defaults()), candidates(), walking,
                SCHEDULE, NOW);
    }

    /** The slow answer: try every candidate, sort by walk. */
    private static List<Pickup> bruteForce(PickupSearch search) {
        return search.nearestFirst().stream()
                .map(c -> search.tryPickupAt(c.point()))
                .flatMap(Optional::stream)
                .sorted(Comparator.comparingDouble((Pickup p) -> p.walk().meters()).thenComparingInt(p -> p.point().index()))
                .toList();
    }

    private static List<Pickup> drain(Iterator<Pickup> it) {
        List<Pickup> all = new ArrayList<>();
        it.forEachRemaining(all::add);
        return all;
    }

    @Test
    void firstPickupIsTheShortestWalkAndCostsOnlyAFewWalkingCalls() {
        AtomicInteger calls = new AtomicInteger();
        WalkingDistance counting = (from, to) -> {
            calls.incrementAndGet();
            return StraightLineWalking.withDetour(1.3).walk(from, to);
        };
        PickupSearch search = search(counting, LEAVE_0832);

        Pickup first = new ShortestWalkPickup().inPreferenceOrder(search).next();

        assertThat(calls.get()).isLessThanOrEqualTo(5);
        assertThat(candidates()).hasSizeGreaterThan(30);
        assertThat(first).isEqualTo(bruteForce(search(StraightLineWalking.withDetour(1.3), LEAVE_0832)).getFirst());
    }

    @Test
    void yieldsEveryWorkingPickupInOrderOfWalk() {
        PickupSearch search = search(StraightLineWalking.withDetour(1.3), LEAVE_0832);
        assertThat(drain(new ShortestWalkPickup().inPreferenceOrder(search))).isEqualTo(bruteForce(search));
    }

    @Test
    void skipsCandidatesTheRiderCannotWalkTo() {
        RoutePoint nearest = candidates().getFirst().point();
        WalkingDistance riverInTheWay = (from, to) -> to.equals(nearest.point())
                ? Optional.empty()
                : StraightLineWalking.withDetour(1.0).walk(from, to);
        PickupSearch search = search(riverInTheWay, LEAVE_0832);

        Pickup first = new ShortestWalkPickup().inPreferenceOrder(search).next();

        assertThat(first.point()).isNotEqualTo(nearest);
        assertThat(first).isEqualTo(bruteForce(search).getFirst());
    }

    @Test
    void nearestByStraightLineIsNotAlwaysTheShortestWalk() {
        // A wall around the nearest point: its walk is three times the straight line. The pickup
        // must be the true shortest walk, not just the first working candidate.
        RoutePoint walled = candidates().getFirst().point();
        WalkingDistance wall = (from, to) -> StraightLineWalking.withDetour(to.equals(walled.point()) ? 3.0 : 1.0)
                .walk(from, to);
        PickupSearch search = search(wall, LEAVE_0832);

        List<Pickup> inOrder = drain(new ShortestWalkPickup().inPreferenceOrder(search));

        assertThat(inOrder.getFirst().point()).isNotEqualTo(walled);
        assertThat(inOrder).isEqualTo(bruteForce(search));
    }

    @Test
    void nothingWhenNoCandidateIsOnTime() {
        Instant tooLate = Instant.parse("2026-12-14T05:00:00Z");
        assertThat(new ShortestWalkPickup().inPreferenceOrder(search(StraightLineWalking.withDetour(1.0), tooLate))
                .hasNext()).isFalse();
    }
}
