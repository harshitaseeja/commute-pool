package io.github.harshitaseeja.commutepool.geo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Drops the points of a path that a map wouldn't miss (Douglas–Peucker): every point dropped is
 * within the tolerance of the simplified line, and the first and last points are always kept.
 * A route has a point every 50 m; a straight road needs only its two ends, so a ride sent to a map
 * shrinks several times over (the way map APIs simplify an overview line).
 *
 * <p>Distances are measured on a flat local projection around the first point: exact to well
 * under a metre across a city, which is all a tolerance of a few metres needs.
 */
public final class PathSimplifier {

    private static final double METERS_PER_DEGREE = Math.toRadians(Distance.EARTH_RADIUS_METERS);

    private PathSimplifier() {
    }

    /** The kept points, in order. A path of fewer than three points comes back as it is. */
    public static List<GeoPoint> simplify(List<GeoPoint> path, double toleranceMeters) {
        Objects.requireNonNull(path, "path");
        if (!(toleranceMeters >= 0) || Double.isInfinite(toleranceMeters)) {
            throw new IllegalArgumentException("tolerance must be finite and >= 0: " + toleranceMeters);
        }
        if (path.size() < 3) {
            return List.copyOf(path);
        }
        Flat flat = Flat.of(path);
        boolean[] keep = keptPoints(flat, toleranceMeters);
        List<GeoPoint> kept = new ArrayList<>();
        for (int i = 0; i < keep.length; i++) {
            if (keep[i]) {
                kept.add(path.get(i));
            }
        }
        return List.copyOf(kept);
    }

    /** Iterative, not recursive: a route of thousands of points can't overflow the stack. */
    private static boolean[] keptPoints(Flat flat, double tolerance) {
        boolean[] keep = new boolean[flat.size()];
        keep[0] = true;
        keep[flat.size() - 1] = true;
        Deque<int[]> spans = new ArrayDeque<>();
        spans.push(new int[] {0, flat.size() - 1});
        while (!spans.isEmpty()) {
            int[] span = spans.pop();
            int furthest = flat.furthestFromChord(span[0], span[1]);
            if (furthest >= 0 && flat.distanceToChord(furthest, span[0], span[1]) > tolerance) {
                keep[furthest] = true;
                spans.push(new int[] {span[0], furthest});
                spans.push(new int[] {furthest, span[1]});
            }
        }
        return keep;
    }

    /** The path in metres east ({@code x}) and north ({@code y}) of its first point. */
    private record Flat(double[] x, double[] y) {

        static Flat of(List<GeoPoint> path) {
            GeoPoint origin = path.getFirst();
            double metersPerDegreeLon = METERS_PER_DEGREE * Math.cos(Math.toRadians(origin.lat()));
            double[] x = new double[path.size()];
            double[] y = new double[path.size()];
            for (int i = 0; i < path.size(); i++) {
                x[i] = (path.get(i).lon() - origin.lon()) * metersPerDegreeLon;
                y[i] = (path.get(i).lat() - origin.lat()) * METERS_PER_DEGREE;
            }
            return new Flat(x, y);
        }

        int size() {
            return x.length;
        }

        /** The point strictly between {@code from} and {@code to} furthest from their chord; -1 if none. */
        int furthestFromChord(int from, int to) {
            int furthest = -1;
            double max = -1;
            for (int i = from + 1; i < to; i++) {
                double d = distanceToChord(i, from, to);
                if (d > max) {
                    max = d;
                    furthest = i;
                }
            }
            return furthest;
        }

        /** Distance from point {@code i} to the segment {@code from}–{@code to}. */
        double distanceToChord(int i, int from, int to) {
            double dx = x[to] - x[from];
            double dy = y[to] - y[from];
            double lengthSquared = dx * dx + dy * dy;
            double t = lengthSquared == 0 ? 0
                    : Math.clamp(((x[i] - x[from]) * dx + (y[i] - y[from]) * dy) / lengthSquared, 0, 1);
            return Math.hypot(x[i] - (x[from] + t * dx), y[i] - (y[from] + t * dy));
        }
    }
}
