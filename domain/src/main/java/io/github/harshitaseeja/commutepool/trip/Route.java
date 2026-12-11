package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The road path a driver chose, as indexed points with offsets, free-flow times and a stoppable flag.
 *
 * <p>Routing engines return few vertices on straight roads (two can be 800 m apart), and pickups
 * and drops can only happen at points we know about. So the route is <em>densified</em>: extra
 * points are interpolated until no two neighbours are more than {@code maxSpacingMeters} apart.
 * That spacing is the resolution of pickup and drop positions.
 *
 * <p>A route never changes after it is built: seat intervals are stored as point indices, so
 * re-densifying a published route would silently move every booking.
 */
public final class Route {

    /** Pickup positions finer than a metre mean nothing; this also stops a typo making millions of points. */
    public static final double MIN_SPACING_METERS = 1.0;

    /** 50 m spacing over 500 km. A longer route is an input error, not a commute. */
    public static final int MAX_POINTS = 10_000;

    private final List<RoutePoint> points;
    private final List<GeoPoint> geometry;

    private Route(List<RoutePoint> points) {
        this.points = List.copyOf(points);
        this.geometry = this.points.stream().map(RoutePoint::point).toList();
    }

    /**
     * Builds a route from a routing engine's polyline.
     *
     * @param vertices          polyline vertices, start to end, with non-decreasing times
     * @param maxSpacingMeters  densify until neighbours are at most this far apart
     * @param stops             decides once, per point, whether a car may stop there
     */
    public static Route densify(List<Vertex> vertices, double maxSpacingMeters, StopPolicy stops) {
        Objects.requireNonNull(stops, "stops");
        validate(vertices, maxSpacingMeters);
        Builder builder = new Builder(stops);
        builder.add(vertices.getFirst().point(), 0, vertices.getFirst().freeFlowSeconds());
        for (int i = 1; i < vertices.size(); i++) {
            builder.addSegment(vertices.get(i - 1), vertices.get(i), maxSpacingMeters);
        }
        if (builder.points.size() < 2) {
            throw new IllegalArgumentException("a route needs at least 2 distinct points");
        }
        return new Route(builder.points);
    }

    /**
     * Rebuilds a stored route from its points, exactly as they were saved. Never re-densifies:
     * bookings refer to point indices, so the points must come back unchanged (ADR-0002).
     */
    public static Route restore(List<RoutePoint> points) {
        if (points.size() < 2 || points.size() > MAX_POINTS) {
            throw new IllegalArgumentException("a route has 2.." + MAX_POINTS + " points: " + points.size());
        }
        for (int i = 0; i < points.size(); i++) {
            RoutePoint p = points.get(i);
            if (p.index() != i) {
                throw new IllegalArgumentException("point " + i + " has index " + p.index());
            }
            Checks.finiteAtLeast(p.offsetMeters(), 0, "offset");
            Checks.finiteAtLeast(p.freeFlowSeconds(), 0, "free-flow seconds");
            if (i > 0 && !(p.offsetMeters() > points.get(i - 1).offsetMeters())) {
                throw new IllegalArgumentException("offsets must increase along the route (point " + i + ")");
            }
            if (i > 0 && p.freeFlowSeconds() < points.get(i - 1).freeFlowSeconds()) {
                throw new IllegalArgumentException("times must not decrease along the route (point " + i + ")");
            }
        }
        return new Route(points);
    }

    private static void validate(List<Vertex> vertices, double maxSpacingMeters) {
        if (vertices.size() < 2) {
            throw new IllegalArgumentException("a route needs at least 2 vertices");
        }
        Checks.finiteAtLeast(maxSpacingMeters, MIN_SPACING_METERS, "spacing");
        for (int i = 1; i < vertices.size(); i++) {
            if (vertices.get(i).freeFlowSeconds() < vertices.get(i - 1).freeFlowSeconds()) {
                throw new IllegalArgumentException("times must not decrease along the route (vertex " + i + ")");
            }
        }
    }

    /** All points, start to end. The list is read-only. */
    public List<RoutePoint> points() {
        return points;
    }

    /** Just the positions, in route order, e.g. for one-to-many distance lookups. Read-only. */
    public List<GeoPoint> geometry() {
        return geometry;
    }

    public RoutePoint point(int index) {
        return points.get(index);
    }

    public int lastIndex() {
        return points.size() - 1;
    }

    public double lengthMeters() {
        return points.getLast().offsetMeters();
    }

    public double freeFlowSeconds() {
        return points.getLast().freeFlowSeconds();
    }

    /** True if both ends of {@code interval} are points of this route where a car may stop. */
    public boolean canServe(SeatInterval interval) {
        return interval.toIndex() <= lastIndex()
                && point(interval.fromIndex()).stoppable()
                && point(interval.toIndex()).stoppable();
    }

    /** Accumulates densified points; keeps {@link #densify} short. */
    private static final class Builder {
        private final StopPolicy stops;
        private final List<RoutePoint> points = new ArrayList<>();
        private double offset;

        Builder(StopPolicy stops) {
            this.stops = stops;
        }

        void addSegment(Vertex from, Vertex to, double maxSpacingMeters) {
            double length = Distance.meters(from.point(), to.point());
            if (length == 0) {
                return; // a repeated vertex adds no road, so it adds no point
            }
            int pieces = (int) Math.ceil(length / maxSpacingMeters);
            if (points.size() + pieces > MAX_POINTS) {
                throw new IllegalArgumentException("route would have more than " + MAX_POINTS + " points");
            }
            double t0 = from.freeFlowSeconds();
            double t1 = to.freeFlowSeconds();
            for (int k = 1; k <= pieces; k++) {
                double f = (double) k / pieces;
                add(from.point().towards(to.point(), f), offset + length * f, t0 + (t1 - t0) * f);
            }
            offset += length;
        }

        void add(GeoPoint point, double offsetMeters, double seconds) {
            points.add(new RoutePoint(points.size(), point, offsetMeters, seconds, stops.canStopAt(point)));
        }
    }
}
