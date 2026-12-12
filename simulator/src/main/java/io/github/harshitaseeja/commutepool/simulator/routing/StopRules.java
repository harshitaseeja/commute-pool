package io.github.harshitaseeja.commutepool.simulator.routing;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Where on a route a car may not stop, from GraphHopper's road details (ADR-0012): on bridges
 * (flyovers, elevated roads), in tunnels (underpasses), on ferries and motorways, and within
 * {@link #RAMP_METERS} of either end of one, where the ramp's approach is rarely tagged.
 * Bengaluru's OSM tags these well (case study bengaluru-traffic-and-roads §4).
 *
 * <p>The buffer is cut exactly: where it ends inside a long segment (a straight road can have
 * vertices hundreds of metres apart), a vertex is inserted there, so only those 50 m lose their
 * stops, not the whole segment (review of M3).
 */
final class StopRules {

    static final Set<String> NO_STOP_ENVIRONMENTS = Set.of("bridge", "tunnel", "ferry");
    static final Set<String> NO_STOP_CLASSES = Set.of("motorway");
    static final double RAMP_METERS = 50;

    /** A stretch of the route, in metres from its start. */
    private record Stretch(double from, double to) {
        boolean contains(double offset) {
            return offset >= from && offset <= to;
        }
    }

    private StopRules() {
    }

    /**
     * @param points        the route, without stop flags
     * @param environments  {@code [from, to, value]} spans of {@code road_environment}
     * @param classes       {@code [from, to, value]} spans of {@code road_class}
     * @return the route with each vertex flagged for the segment that starts at it, and a vertex
     *         added wherever a no-stop stretch begins or ends inside a segment
     */
    static List<TimedPoint> apply(List<TimedPoint> points, List<List<Object>> environments, List<List<Object>> classes) {
        double[] offset = offsets(points);
        boolean[] noStop = new boolean[points.size()];
        mark(noStop, environments, NO_STOP_ENVIRONMENTS);
        mark(noStop, classes, NO_STOP_CLASSES);
        List<Stretch> stretches = widened(noStop, offset);
        return split(points, offset, stretches);
    }

    /** Marks segment i (vertex i to i+1) for every span whose value is in {@code values}. */
    private static void mark(boolean[] noStop, List<List<Object>> spans, Set<String> values) {
        for (List<Object> span : spans) {
            if (values.contains(String.valueOf(span.get(2)))) {
                for (int i = ((Number) span.get(0)).intValue(); i < ((Number) span.get(1)).intValue(); i++) {
                    noStop[i] = true;
                }
            }
        }
    }

    /** Each run of no-stop segments as a stretch, widened by {@link #RAMP_METERS} both ways and merged. */
    private static List<Stretch> widened(boolean[] noStop, double[] offset) {
        List<Stretch> out = new ArrayList<>();
        int last = offset.length - 1;
        for (int i = 0; i < last; i++) {
            if (!noStop[i]) {
                continue;
            }
            int end = i;
            while (end + 1 < last && noStop[end + 1]) {
                end++;
            }
            Stretch s = new Stretch(Math.max(0, offset[i] - RAMP_METERS), Math.min(offset[last], offset[end + 1] + RAMP_METERS));
            if (!out.isEmpty() && out.getLast().to() >= s.from()) {
                s = new Stretch(out.removeLast().from(), s.to());
            }
            out.add(s);
            i = end;
        }
        return out;
    }

    /** The route with stretch ends inserted as vertices, and every vertex flagged. */
    private static List<TimedPoint> split(List<TimedPoint> points, double[] offset, List<Stretch> stretches) {
        List<TimedPoint> out = new ArrayList<>();
        for (int i = 0; i < points.size() - 1; i++) {
            List<Double> cuts = new ArrayList<>();
            for (Stretch s : stretches) {
                for (double edge : new double[]{s.from(), s.to()}) {
                    if (edge > offset[i] && edge < offset[i + 1]) {
                        cuts.add(edge);
                    }
                }
            }
            cuts.sort(Double::compare);
            double from = offset[i];
            TimedPoint start = points.get(i);
            for (double cut : cuts) {
                out.add(start.withStopAllowed(!inAny(stretches, (from + cut) / 2)));
                start = interpolate(points.get(i), points.get(i + 1), (cut - offset[i]) / (offset[i + 1] - offset[i]));
                from = cut;
            }
            out.add(start.withStopAllowed(!inAny(stretches, (from + offset[i + 1]) / 2)));
        }
        TimedPoint last = points.getLast();
        out.add(last.withStopAllowed(!inAny(stretches, offset[offset.length - 1])));
        return out;
    }

    private static boolean inAny(List<Stretch> stretches, double offset) {
        return stretches.stream().anyMatch(s -> s.contains(offset));
    }

    private static TimedPoint interpolate(TimedPoint a, TimedPoint b, double f) {
        return new TimedPoint(a.lat() + (b.lat() - a.lat()) * f, a.lon() + (b.lon() - a.lon()) * f,
                a.seconds() + (b.seconds() - a.seconds()) * f);
    }

    private static double[] offsets(List<TimedPoint> points) {
        double[] offset = new double[points.size()];
        for (int i = 1; i < points.size(); i++) {
            offset[i] = offset[i - 1] + meters(points.get(i - 1), points.get(i));
        }
        return offset;
    }

    private static double meters(TimedPoint a, TimedPoint b) {
        double meanLat = Math.toRadians((a.lat() + b.lat()) / 2);
        double dx = Math.toRadians(b.lon() - a.lon()) * Math.cos(meanLat);
        double dy = Math.toRadians(b.lat() - a.lat());
        return 6_371_008.8 * Math.sqrt(dx * dx + dy * dy);
    }
}
