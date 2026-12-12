package io.github.harshitaseeja.commutepool.app.adapter.out.walking;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class WalkingTreeTest {

    private static final GeoPoint ORIGIN = new GeoPoint(12.9121, 77.6446);

    /**
     * Snapped at the root, 10 m east of the origin; an edge 300 m east from there; a long edge
     * 600 m north from that node, which a pickup halfway along reaches without any node near it.
     */
    private static final String CSV = """
            longitude,latitude,distance,prev_longitude,prev_latitude,prev_distance
            77.644692,12.9121,0,null,null,0
            77.647458,12.9121,300,77.644692,12.9121,0
            77.647458,12.917496,900,77.647458,12.9121,300
            """;

    private static final double LIMIT = 2_075;

    private static double toRoot() {
        return Distance.meters(ORIGIN, new GeoPoint(12.9121, 77.644692));
    }

    @Test
    void walksToTheRootThenAlongTheTree() {
        WalkingTree tree = WalkingTree.fromCsv(ORIGIN, CSV, LIMIT);
        GeoPoint nearSecond = Distance.moved(new GeoPoint(12.9121, 77.647458), Math.PI, 20); // 20 m south of it

        assertThat(tree.metersTo(nearSecond).orElseThrow()).isCloseTo(toRoot() + 300 + 20, within(1.0));
    }

    @Test
    void reachesTheMiddleOfALongBlock() {
        WalkingTree tree = WalkingTree.fromCsv(ORIGIN, CSV, LIMIT);
        GeoPoint halfwayUp = Distance.moved(new GeoPoint(12.9121, 77.647458), 0, 300); // 300 m from both nodes
        GeoPoint besideIt = Distance.moved(halfwayUp, Math.PI / 2, 30);

        assertThat(tree.metersTo(besideIt).orElseThrow()).isCloseTo(toRoot() + 300 + 300 + 30, within(1.5));
    }

    @Test
    void pointsFarFromEveryEdgeAreOutOfReach() {
        WalkingTree tree = WalkingTree.fromCsv(ORIGIN, CSV, LIMIT);
        GeoPoint offThePaths = Distance.moved(new GeoPoint(12.9121, 77.647458), Math.PI, WalkingTree.SNAP_METERS + 10);

        assertThat(tree.metersTo(offThePaths)).isEmpty();
        assertThat(tree.size()).isEqualTo(3);
    }

    @Test
    void refusesAnswersThatAreNotTheTreeWeAskedFor() {
        assertThatThrownBy(() -> WalkingTree.fromCsv(ORIGIN, "longitude,latitude,distance\n1,2,0", LIMIT))
                .as("wrong columns").isInstanceOf(IllegalArgumentException.class);
        String farAway = WalkingTree.HEADER + "\n77.6446,12.9121,0,null,null,0\n80.0,13.0,500,77.6446,12.9121,0\n";
        assertThatThrownBy(() -> WalkingTree.fromCsv(ORIGIN, farAway, LIMIT))
                .as("a node ~260 km away").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEmptyTreeReachesNothing() {
        WalkingTree empty = WalkingTree.fromCsv(ORIGIN, WalkingTree.HEADER + "\n", LIMIT);

        assertThat(empty.size()).isZero();
        assertThat(empty.metersTo(ORIGIN)).isEmpty();
    }

    @Test
    void agreesWithAPlainSearchOverEveryEdge() {
        SplittableRandom random = new SplittableRandom(11);
        int n = 600;
        double[][] edges = new double[n][];
        for (int i = 0; i < n; i++) {
            GeoPoint a = new GeoPoint(ORIGIN.lat() + (random.nextDouble() - 0.5) * 0.036, ORIGIN.lon() + (random.nextDouble() - 0.5) * 0.036);
            GeoPoint b = Distance.moved(a, random.nextDouble() * 2 * Math.PI, random.nextDouble() * 200);
            edges[i] = new double[]{a.lat(), a.lon(), b.lat(), b.lon(), random.nextDouble() * 2_000, Distance.meters(a, b)};
        }
        WalkingTree tree = WalkingTree.of(ORIGIN, edges);
        for (int q = 0; q < 150; q++) {
            GeoPoint to = new GeoPoint(ORIGIN.lat() + (random.nextDouble() - 0.5) * 0.04, ORIGIN.lon() + (random.nextDouble() - 0.5) * 0.04);
            // Edges right at the edge of reach may fall either side under the flat projection, so
            // the answer lies between "edges surely within reach" and "edges possibly within it".
            double surely = Double.POSITIVE_INFINITY;
            double possibly = Double.POSITIVE_INFINITY;
            for (double[] e : edges) {
                surely = Math.min(surely, slowWalkVia(e, to, WalkingTree.SNAP_METERS - 1));
                possibly = Math.min(possibly, slowWalkVia(e, to, WalkingTree.SNAP_METERS + 1));
            }
            if (surely < Double.POSITIVE_INFINITY) {
                assertThat(tree.metersTo(to).orElseThrow()).isBetween(possibly - 1, surely + 1);
            }
        }
    }

    /**
     * The same walk the slow way: find the point's foot on the edge (its closest point, by
     * sampling every 25 cm with haversine distances), then walk there along the edge and step off.
     */
    private static double slowWalkVia(double[] e, GeoPoint to, double reach) {
        GeoPoint a = new GeoPoint(e[0], e[1]);
        GeoPoint b = new GeoPoint(e[2], e[3]);
        int steps = Math.max(1, (int) (e[5] * 4));
        double footT = 0;
        double off = Double.POSITIVE_INFINITY;
        for (int s = 0; s <= steps; s++) {
            double t = (double) s / steps;
            double d = Distance.meters(a.towards(b, t), to);
            if (d < off) {
                off = d;
                footT = t;
            }
        }
        return off <= reach ? e[4] + footT * e[5] + off : Double.POSITIVE_INFINITY;
    }
}
