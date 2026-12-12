package io.github.harshitaseeja.commutepool.simulator.routing;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Seconds from the start to every vertex of a GraphHopper route.
 *
 * <p>GraphHopper reports time as "details": {@code [from, to, ms]} spans over vertex indices,
 * one per road edge, where an edge can bend through several vertices. Within a span the time is
 * shared out by length, i.e. at the edge's constant speed.
 */
final class RouteTimes {

    private RouteTimes() {
    }

    /**
     * @param coordinates  {@code [lon, lat]} pairs, as GraphHopper returns them
     * @param timeSpans    {@code [fromIndex, toIndex, milliseconds]} covering the whole route
     */
    static List<TimedPoint> timed(List<List<Double>> coordinates, List<List<Number>> timeSpans) {
        double[] seconds = new double[coordinates.size()];
        int expectedFrom = 0;
        for (List<Number> span : timeSpans) {
            int from = span.get(0).intValue();
            int to = span.get(1).intValue();
            if (from != expectedFrom || to <= from || to >= coordinates.size()) {
                throw new IllegalArgumentException("time spans must cover the route in order; got " + span);
            }
            spread(coordinates, seconds, from, to, span.get(2).doubleValue() / 1000);
            expectedFrom = to;
        }
        if (expectedFrom != coordinates.size() - 1) {
            throw new IllegalArgumentException("time spans stop at vertex " + expectedFrom + " of " + coordinates.size());
        }
        return IntStream.range(0, coordinates.size())
                .mapToObj(i -> new TimedPoint(coordinates.get(i).get(1), coordinates.get(i).get(0), seconds[i]))
                .toList();
    }

    /** Fills seconds[from+1 .. to] from seconds[from], sharing {@code spanSeconds} by segment length. */
    private static void spread(List<List<Double>> coords, double[] seconds, int from, int to, double spanSeconds) {
        double total = 0;
        for (int i = from; i < to; i++) {
            total += segmentMeters(coords.get(i), coords.get(i + 1));
        }
        for (int i = from; i < to; i++) {
            double share = total == 0 ? 1.0 / (to - from) : segmentMeters(coords.get(i), coords.get(i + 1)) / total;
            seconds[i + 1] = seconds[i] + spanSeconds * share;
        }
    }

    /** Equirectangular distance: exact enough for the few metres between neighbouring vertices. */
    private static double segmentMeters(List<Double> a, List<Double> b) {
        double meanLat = Math.toRadians((a.get(1) + b.get(1)) / 2);
        double dx = Math.toRadians(b.get(0) - a.get(0)) * Math.cos(meanLat);
        double dy = Math.toRadians(b.get(1) - a.get(1));
        return 6_371_008.8 * Math.sqrt(dx * dx + dy * dy);
    }
}
