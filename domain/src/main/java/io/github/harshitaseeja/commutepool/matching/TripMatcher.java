package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.BoundingBox;
import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.SeatMap;
import io.github.harshitaseeja.commutepool.trip.Trip;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static io.github.harshitaseeja.commutepool.matching.Rejection.NO_DROP_AFTER_PICKUP;
import static io.github.harshitaseeja.commutepool.matching.Rejection.NO_FREE_SEAT_NEARBY;
import static io.github.harshitaseeja.commutepool.matching.Rejection.NO_PICKUP_ON_TIME;
import static io.github.harshitaseeja.commutepool.matching.Rejection.ROUTE_NOT_NEARBY;
import static io.github.harshitaseeja.commutepool.matching.Rejection.SAME_START_AND_DESTINATION;

/**
 * Decides whether one trip can serve one rider, and how well (framing §6).
 *
 * <ol>
 *   <li><b>Nearby:</b> stoppable points within the pickup radius by straight line (a bounding
 *       box first, then haversine).</li>
 *   <li><b>Room:</b> of those, points where the car has free seats.</li>
 *   <li><b>Promising:</b> of those, points whose best possible drop would score (see
 *       {@link Progress}); no walking call is spent on the rest.</li>
 *   <li><b>Pickup and drop:</b> the {@link PickupStrategy} orders the promising points the rider
 *       can walk to in time; for each, the drop is the stoppable point after it, before the car
 *       fills up, closest to the destination. The first pickup whose drop scores wins.</li>
 * </ol>
 *
 * <p>When nothing works, the rejection is the one for the most promising pickup. Which trips to
 * check, and in what order, is the search's job; this class sees one trip.
 */
public final class TripMatcher {

    /** The car must do at least half of the rider's progress; the rest may be walking (framing §6.2). */
    public static final double MIN_CAR_SHARE = 0.5;

    /** Start and destination closer than this count as the same place. */
    static final double SAME_PLACE_METERS = 1.0;

    private final WalkingDistance walking;
    private final DistanceToDestination toDestination;
    private final TrafficModel traffic;
    private final PickupStrategy pickups;

    public TripMatcher(WalkingDistance walking, DistanceToDestination toDestination, TrafficModel traffic,
                       PickupStrategy pickups) {
        this.walking = Objects.requireNonNull(walking, "walking");
        this.toDestination = Objects.requireNonNull(toDestination, "toDestination");
        this.traffic = Objects.requireNonNull(traffic, "traffic");
        this.pickups = Objects.requireNonNull(pickups, "pickups");
    }

    /** v1 rules: straight-line distance to the destination and the shortest-walk pickup. */
    public static TripMatcher v1(WalkingDistance walking, TrafficModel traffic) {
        return new TripMatcher(walking, DistanceToDestination.STRAIGHT_LINE, traffic, new ShortestWalkPickup());
    }

    /** The offer {@code trip} can make to {@code query} at {@code now}, or why it can't. */
    public MatchResult match(Trip trip, RideQuery query, Instant now) {
        return new Attempt(trip, query, now).run();
    }

    /**
     * What search may use to skip trips for {@code query} without losing an offer (ADR-0007,
     * ADR-0008): the pickup area ({@link RideQuery#pickupArea()}), the drop area, and the score
     * bound.
     *
     * <p>The drop area: an offer needs a match of at least minMatch, that is
     * {@code (d(S,D) − d(drop,D)) / d(S,D) >= minMatch} ({@link Progress}), so
     * {@code d(drop,D) <= (1 − minMatch) · d(S,D)}; and the straight line to the destination is
     * never longer than {@code d(drop,D)} ({@link DistanceToDestination}'s contract).
     */
    public SearchBounds searchBounds(RideQuery query) {
        double startToDestination = distancesToDestination(List.of(query.start()), query.destination())[0];
        Circle dropArea = new Circle(query.destination(), (1 - query.settings().minMatch()) * startToDestination);
        return new SearchBounds(query.pickupArea(), dropArea, startToDestination);
    }

    private static MatchResult rejected(Rejection reason) {
        return new MatchResult.Rejected(reason);
    }

    /** Asks the port, and refuses nonsense (wrong length, NaN, negative, infinite) instead of matching on it. */
    private double[] distancesToDestination(List<GeoPoint> points, GeoPoint destination) {
        double[] meters = toDestination.meters(points, destination);
        if (meters.length != points.size()) {
            throw new IllegalStateException("DistanceToDestination returned " + meters.length
                    + " distances for " + points.size() + " points");
        }
        if (Arrays.stream(meters).anyMatch(m -> !(m >= 0) || Double.isInfinite(m))) {
            throw new IllegalStateException("DistanceToDestination returned " + Arrays.toString(meters));
        }
        return meters;
    }

    /**
     * What the steps after the cheap geometric filters share, worked out once per trip.
     *
     * @param toDestination  distance from each route point to the destination
     * @param bestDropAhead  for each point, the smallest {@code toDestination} of any stoppable
     *                       point after it, ignoring seats; infinite if there is none
     */
    private record Context(SeatMap seats, DriverSchedule schedule, double[] toDestination, double[] bestDropAhead) {
    }

    /**
     * One trip matched against one query. Holds what every step needs so each step is a short
     * method with few parameters (the "method object" pattern).
     */
    private final class Attempt {
        private final Trip trip;
        private final RideQuery query;
        private final Instant now;
        private final Route route;
        private final double startToDestination;

        Attempt(Trip trip, RideQuery query, Instant now) {
            this.trip = Objects.requireNonNull(trip, "trip");
            this.query = Objects.requireNonNull(query, "query");
            this.now = Objects.requireNonNull(now, "now");
            this.route = trip.route();
            this.startToDestination = distancesToDestination(List.of(query.start()), query.destination())[0];
        }

        MatchResult run() {
            if (startToDestination < SAME_PLACE_METERS) {
                return rejected(SAME_START_AND_DESTINATION);
            }
            List<PickupCandidate> nearby = nearbyNearestFirst();
            if (nearby.isEmpty()) {
                return rejected(ROUTE_NOT_NEARBY);
            }
            SeatMap seats = trip.seatMap(now);
            List<PickupCandidate> withRoom = nearby.stream()
                    .filter(c -> seats.hasRoomAt(c.point().index(), query.settings().seats()))
                    .toList();
            if (withRoom.isEmpty()) {
                return rejected(NO_FREE_SEAT_NEARBY);
            }
            return fromCandidates(withRoom, context(seats));
        }

        private MatchResult fromCandidates(List<PickupCandidate> withRoom, Context ctx) {
            List<PickupCandidate> promising = withRoom.stream()
                    .filter(c -> bestCaseRejection(c, ctx).isEmpty())
                    .toList();
            if (promising.isEmpty()) {
                return rejected(bestCaseRejection(withRoom.getFirst(), ctx).orElseThrow());
            }
            PickupSearch search = new PickupSearch(query, promising, walking, ctx.schedule(), now);
            return firstOffer(pickups.inPreferenceOrder(search), ctx);
        }

        /** Stoppable points (not the last) within the radius by straight line, nearest first. */
        private List<PickupCandidate> nearbyNearestFirst() {
            double radius = query.settings().pickupRadiusMeters();
            BoundingBox box = BoundingBox.around(query.start(), radius);
            List<PickupCandidate> nearby = new ArrayList<>();
            for (int i = 0; i < route.lastIndex(); i++) {
                if (!route.stoppableAt(i)) {
                    continue;
                }
                GeoPoint position = route.position(i);
                if (box.contains(position)) {
                    double straight = Distance.meters(query.start(), position);
                    if (straight <= radius) {
                        nearby.add(new PickupCandidate(route.point(i), straight));
                    }
                }
            }
            nearby.sort(Comparator.comparingDouble(PickupCandidate::straightLineMeters));
            return nearby;
        }

        private Context context(SeatMap seats) {
            double[] distances = distancesToDestination(route.geometry(), query.destination());
            double[] bestAhead = new double[distances.length];
            bestAhead[route.lastIndex()] = Double.POSITIVE_INFINITY;
            for (int i = route.lastIndex() - 1; i >= 0; i--) {
                double next = route.stoppableAt(i + 1) ? distances[i + 1] : Double.POSITIVE_INFINITY;
                bestAhead[i] = Math.min(bestAhead[i + 1], next);
            }
            return new Context(seats, DriverSchedule.of(trip, traffic), distances, bestAhead);
        }

        /** Why {@code candidate} can't lead to an offer even with its best possible drop; empty if it might. */
        private Optional<Rejection> bestCaseRejection(PickupCandidate candidate, Context ctx) {
            int i = candidate.point().index();
            double bestDrop = ctx.bestDropAhead()[i];
            if (Double.isInfinite(bestDrop)) {
                return Optional.of(NO_DROP_AFTER_PICKUP);
            }
            return new Progress(startToDestination, ctx.toDestination()[i], bestDrop)
                    .rejection(query.settings().minMatch());
        }

        /** Tries pickups in the strategy's order; the first that leads to an offer wins. */
        private MatchResult firstOffer(Iterator<Pickup> inOrder, Context ctx) {
            MatchResult firstFailure = null;
            while (inOrder.hasNext()) {
                MatchResult result = fromPickup(inOrder.next(), ctx);
                if (result instanceof Offer) {
                    return result;
                }
                if (firstFailure == null) {
                    firstFailure = result;
                }
            }
            return firstFailure != null ? firstFailure : rejected(NO_PICKUP_ON_TIME);
        }

        private MatchResult fromPickup(Pickup pickup, Context ctx) {
            int drop = bestDropIndex(pickup.point().index(), ctx);
            if (drop < 0) {
                return rejected(NO_DROP_AFTER_PICKUP);
            }
            Progress progress = new Progress(startToDestination, ctx.toDestination()[pickup.point().index()],
                    atLeastStraightLine(drop, ctx));
            return progress.rejection(query.settings().minMatch())
                    .map(TripMatcher::rejected)
                    .orElseGet(() -> offer(pickup, route.point(drop), progress, ctx));
        }

        /**
         * The drop's distance to the destination, never less than the straight line: the
         * {@link DistanceToDestination} contract, which search depends on (ADR-0008).
         */
        private double atLeastStraightLine(int drop, Context ctx) {
            return Math.max(ctx.toDestination()[drop], Distance.meters(route.position(drop), query.destination()));
        }

        /** The stoppable point after the pickup, reachable with the seats free, closest to the destination; -1 if none. */
        private int bestDropIndex(int pickupIndex, Context ctx) {
            int last = ctx.seats().furthestDrop(pickupIndex, query.settings().seats());
            int best = -1;
            for (int j = pickupIndex + 1; j <= last; j++) {
                if (route.stoppableAt(j) && (best < 0 || ctx.toDestination()[j] < ctx.toDestination()[best])) {
                    best = j;
                }
            }
            return best;
        }

        private Offer offer(Pickup pickup, RoutePoint drop, Progress progress, Context ctx) {
            List<GeoPoint> ridePath = route.geometry().subList(pickup.point().index(), drop.index() + 1);
            return new Offer(trip.id(), pickup.point(), drop, pickup.walk(), pickup.eta(),
                    ctx.schedule().etaAt(drop), progress.matchFraction(), progress.carShare(),
                    progress.dropToDestination(), ridePath);
        }
    }
}
