package io.github.harshitaseeja.commutepool.trip;

import io.github.harshitaseeja.commutepool.common.Checks;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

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
 *
 * <p>Stored as five primitive arrays, one element per point, not as point objects: ~17 KB for a
 * Tier B route instead of ~44 KB (measured, experiment 003 §6), because search keeps the day's routes in memory (ADR-0009).
 * {@link RoutePoint}s are made when asked for; nothing outside this class can tell.
 */
public final class Route {

    /** Pickup positions finer than a metre mean nothing; this also stops a typo making millions of points. */
    public static final double MIN_SPACING_METERS = 1.0;

    /** 50 m spacing over 500 km. A longer route is an input error, not a commute. */
    public static final int MAX_POINTS = 10_000;

    private final double[] lat;
    private final double[] lon;
    private final double[] offsetMeters;
    private final double[] freeFlowSeconds;
    private final boolean[] stoppable;
    private final List<RoutePoint> points = new PointView();
    private final List<GeoPoint> geometry = new GeometryView();

    /** Takes ownership of the arrays: callers pass fresh ones and never touch them again. */
    private Route(double[] lat, double[] lon, double[] offsetMeters, double[] freeFlowSeconds, boolean[] stoppable) {
        this.lat = lat;
        this.lon = lon;
        this.offsetMeters = offsetMeters;
        this.freeFlowSeconds = freeFlowSeconds;
        this.stoppable = stoppable;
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
        builder.add(vertices.getFirst().point(), 0, vertices.getFirst().freeFlowSeconds(), vertices.getFirst().stopAllowed());
        for (int i = 1; i < vertices.size(); i++) {
            builder.addSegment(vertices.get(i - 1), vertices.get(i), maxSpacingMeters);
        }
        if (builder.points.size() < 2) {
            throw new IllegalArgumentException("a route needs at least 2 distinct points");
        }
        return restore(builder.points);
    }

    /**
     * Rebuilds a stored route from its points, exactly as they were saved. Never re-densifies:
     * bookings refer to point indices, so the points must come back unchanged (ADR-0002).
     */
    public static Route restore(List<RoutePoint> points) {
        int n = checkedSize(points.size());
        double[] lat = new double[n];
        double[] lon = new double[n];
        double[] offsets = new double[n];
        double[] times = new double[n];
        boolean[] stops = new boolean[n];
        for (int i = 0; i < n; i++) {
            RoutePoint p = points.get(i);
            if (p.index() != i) {
                throw new IllegalArgumentException("point " + i + " has index " + p.index());
            }
            lat[i] = p.point().lat();
            lon[i] = p.point().lon();
            offsets[i] = p.offsetMeters();
            times[i] = p.freeFlowSeconds();
            stops[i] = p.stoppable();
        }
        return restoreOwned(lat, lon, offsets, times, stops);
    }

    /**
     * Rebuilds a stored route from one array per field, index {@code i} being point {@code i}, with
     * the same checks as {@link #restore(List)} but without making an object per point. The arrays
     * are copied.
     */
    public static Route restore(double[] lat, double[] lon, double[] offsetMeters, double[] freeFlowSeconds,
                                boolean[] stoppable) {
        int n = checkedSize(lat.length);
        if (lon.length != n || offsetMeters.length != n || freeFlowSeconds.length != n || stoppable.length != n) {
            throw new IllegalArgumentException("route arrays differ in length");
        }
        return restoreOwned(lat.clone(), lon.clone(), offsetMeters.clone(), freeFlowSeconds.clone(), stoppable.clone());
    }

    /** {@code n}, if a route may have that many points; checked before anything is allocated. */
    private static int checkedSize(int n) {
        if (n < 2 || n > MAX_POINTS) {
            throw new IllegalArgumentException("a route has 2.." + MAX_POINTS + " points: " + n);
        }
        return n;
    }

    private static Route restoreOwned(double[] lat, double[] lon, double[] offsets, double[] times, boolean[] stops) {
        for (int i = 0; i < lat.length; i++) {
            checkPoint(i, lat, lon, offsets, times);
        }
        return new Route(lat, lon, offsets, times, stops);
    }

    /** The rules every stored point obeys, alone and against the point before it. */
    private static void checkPoint(int i, double[] lat, double[] lon, double[] offsets, double[] times) {
        new GeoPoint(lat[i], lon[i]); // throws if out of range
        Checks.finiteAtLeast(offsets[i], 0, "offset");
        Checks.finiteAtLeast(times[i], 0, "free-flow seconds");
        if (i > 0 && !(offsets[i] > offsets[i - 1])) {
            throw new IllegalArgumentException("offsets must increase along the route (point " + i + ")");
        }
        if (i > 0 && times[i] < times[i - 1]) {
            throw new IllegalArgumentException("times must not decrease along the route (point " + i + ")");
        }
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
        return new RoutePoint(index, position(index), offsetMeters[index], freeFlowSeconds[index], stoppable[index]);
    }

    /** Where point {@code index} is: {@code point(index).point()}, without making the rest. */
    public GeoPoint position(int index) {
        return new GeoPoint(lat[index], lon[index]);
    }

    /** Whether a car may stop at point {@code index}: {@code point(index).stoppable()}, cheaply. */
    public boolean stoppableAt(int index) {
        return stoppable[index];
    }

    public int lastIndex() {
        return lat.length - 1;
    }

    public double lengthMeters() {
        return offsetMeters[lastIndex()];
    }

    public double freeFlowSeconds() {
        return freeFlowSeconds[lastIndex()];
    }

    /** True if both ends of {@code interval} are points of this route where a car may stop. */
    public boolean canServe(SeatInterval interval) {
        return interval.toIndex() <= lastIndex()
                && stoppable[interval.fromIndex()]
                && stoppable[interval.toIndex()];
    }

    /** {@link #points()}: a point object made per {@code get}. */
    private final class PointView extends AbstractList<RoutePoint> implements RandomAccess {
        @Override
        public RoutePoint get(int index) {
            return point(index);
        }

        @Override
        public int size() {
            return lat.length;
        }
    }

    /** {@link #geometry()}: a position made per {@code get}. */
    private final class GeometryView extends AbstractList<GeoPoint> implements RandomAccess {
        @Override
        public GeoPoint get(int index) {
            return position(index);
        }

        @Override
        public int size() {
            return lat.length;
        }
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
                // A repeated vertex adds no road, so no point; but if the road starting there
                // forbids stops (a flyover begins), the point already there may not be a stop.
                if (!to.stopAllowed()) {
                    forbidStopAtLastPoint();
                }
                return;
            }
            int pieces = (int) Math.ceil(length / maxSpacingMeters);
            if (points.size() + pieces > MAX_POINTS) {
                throw new IllegalArgumentException("route would have more than " + MAX_POINTS + " points");
            }
            double t0 = from.freeFlowSeconds();
            double t1 = to.freeFlowSeconds();
            for (int k = 1; k <= pieces; k++) {
                double f = (double) k / pieces;
                // Inside a segment, the segment's own flag; at its end vertex, both roads that
                // meet there must allow a stop (the end of a flyover is still on the flyover).
                boolean roadAllows = from.stopAllowed() && (k < pieces || to.stopAllowed());
                add(from.point().towards(to.point(), f), offset + length * f, t0 + (t1 - t0) * f, roadAllows);
            }
            offset += length;
        }

        void forbidStopAtLastPoint() {
            RoutePoint last = points.removeLast();
            points.add(new RoutePoint(last.index(), last.point(), last.offsetMeters(), last.freeFlowSeconds(), false));
        }

        void add(GeoPoint point, double offsetMeters, double seconds, boolean roadAllows) {
            points.add(new RoutePoint(points.size(), point, offsetMeters, seconds, roadAllows && stops.canStopAt(point)));
        }
    }
}
