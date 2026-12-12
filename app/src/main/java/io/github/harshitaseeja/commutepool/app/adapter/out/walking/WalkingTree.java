package io.github.harshitaseeja.commutepool.app.adapter.out.walking;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;

import java.util.OptionalDouble;
import java.util.function.IntToDoubleFunction;

/**
 * Walking distances from one origin to anywhere near its footpaths: a routing engine's
 * shortest-path tree (GraphHopper's {@code /spt}), kept as the tree's edges and indexed so the
 * walk to any point is a few multiplications (ADR-0012).
 *
 * <p>Each tree edge runs from a parent node (walked to in {@code fromMeters}) to a child, as a
 * straight chord (GraphHopper's tower nodes, a few to a hundred metres apart). The walk
 * to a point is the best, over edges within {@link #SNAP_METERS}, of "walk to the parent, along
 * the edge to the point's foot on it, then straight to the point". Edges, not just nodes: a pickup
 * in the middle of a long block is often far from both junctions (5% of pickups were further than
 * 75 m from any node: experiment 005 §3). The tree holds only shortest-path edges, not every
 * street: a street whose two ends are reached by other paths is missing, so "no edge nearby" means
 * "don't know", and the adapter falls back to the straight line for it.
 *
 * <p>Built for speed, because search asks it about every candidate pickup. Edges are in metres on
 * a flat local projection around the origin (exact to well under a metre over a few kilometres)
 * and bucketed into a grid of {@link #SNAP_METERS} cells stored as plain arrays.
 */
final class WalkingTree {

    /** A point further than this from every edge of the tree can't be reached on foot. */
    static final double SNAP_METERS = 75;

    private static final double METERS_PER_DEGREE = Math.toRadians(1) * Distance.EARTH_RADIUS_METERS;

    private final double originLat;
    private final double originLon;
    private final double metersPerDegreeLon;
    private final double[] ax;
    private final double[] ay;
    private final double[] bx;
    private final double[] by;
    private final double[] fromMeters;
    private final double[] lengthMeters;
    private final Grid grid;

    private WalkingTree(GeoPoint origin, int n) {
        this.originLat = origin.lat();
        this.originLon = origin.lon();
        this.metersPerDegreeLon = METERS_PER_DEGREE * Math.cos(Math.toRadians(originLat));
        this.ax = new double[n];
        this.ay = new double[n];
        this.bx = new double[n];
        this.by = new double[n];
        this.fromMeters = new double[n];
        this.lengthMeters = new double[n];
        this.grid = null;
    }

    private WalkingTree(WalkingTree edges, Grid grid) {
        this.originLat = edges.originLat;
        this.originLon = edges.originLon;
        this.metersPerDegreeLon = edges.metersPerDegreeLon;
        this.ax = edges.ax;
        this.ay = edges.ay;
        this.bx = edges.bx;
        this.by = edges.by;
        this.fromMeters = edges.fromMeters;
        this.lengthMeters = edges.lengthMeters;
        this.grid = grid;
    }

    /** The CSV columns {@link #fromCsv} reads, in this order. */
    static final String HEADER = "longitude,latitude,distance,prev_longitude,prev_latitude,prev_distance";
    /** Nodes may lie this much beyond the requested limit (a long last edge); further is garbage. */
    static final double REACH_SLACK_METERS = 1_000;

    /**
     * Reads GraphHopper's {@code /spt} CSV ({@link #HEADER}). The root has no parent ({@code null});
     * every distance gets the straight line from {@code origin} to the root, where GraphHopper
     * snapped it.
     *
     * @param limitMeters the distance limit asked for: a node much further from the origin means
     *                    the answer is garbage, refused before it can size a huge grid
     * @throws IllegalArgumentException if the CSV isn't a tree we asked for
     */
    static WalkingTree fromCsv(GeoPoint origin, String csv, double limitMeters) {
        String[] lines = csv.strip().split("\n");
        if (!HEADER.equals(lines[0].strip())) {
            throw new IllegalArgumentException("unexpected /spt columns: " + lines[0]);
        }
        WalkingTree t = new WalkingTree(origin, lines.length - 1);
        double reach = limitMeters + REACH_SLACK_METERS;
        double toRoot = 0;
        for (int i = 0; i < lines.length - 1; i++) {
            String[] f = lines[i + 1].split(",");
            double lon = Double.parseDouble(f[0]);
            double lat = Double.parseDouble(f[1]);
            double meters = Double.parseDouble(f[2]);
            boolean root = "null".equals(f[3]);
            double parentLon = root ? lon : Double.parseDouble(f[3]);
            double parentLat = root ? lat : Double.parseDouble(f[4]);
            double parentMeters = root ? meters : Double.parseDouble(f[5]);
            if (Distance.meters(origin, new GeoPoint(lat, lon)) > reach) {
                throw new IllegalArgumentException("node " + lat + "," + lon + " is beyond the tree's reach");
            }
            if (root) {
                toRoot = Distance.meters(origin, new GeoPoint(lat, lon));
            }
            t.set(i, parentLat, parentLon, lat, lon, parentMeters, meters - parentMeters);
        }
        for (int i = 0; i < t.fromMeters.length; i++) {
            t.fromMeters[i] += toRoot;
        }
        return t.indexed();
    }

    /** A tree from edges given directly in degrees (for tests). */
    static WalkingTree of(GeoPoint origin, double[][] edges) {
        WalkingTree t = new WalkingTree(origin, edges.length);
        for (int i = 0; i < edges.length; i++) {
            double[] e = edges[i]; // fromLat, fromLon, toLat, toLon, fromMeters, lengthMeters
            t.set(i, e[0], e[1], e[2], e[3], e[4], e[5]);
        }
        return t.indexed();
    }

    /** The walking metres to {@code to}, or empty if it isn't within reach. */
    OptionalDouble metersTo(GeoPoint to) {
        double px = x(to.lon());
        double py = y(to.lat());
        double best = grid.nearbyEdges(px, py, i -> walkVia(i, px, py));
        return best == Double.POSITIVE_INFINITY ? OptionalDouble.empty() : OptionalDouble.of(best);
    }

    int size() {
        return ax.length;
    }

    /** The walk to (px, py) along edge i, or infinity if the point is too far from it. */
    private double walkVia(int i, double px, double py) {
        double ex = bx[i] - ax[i];
        double ey = by[i] - ay[i];
        double squaredLength = ex * ex + ey * ey;
        double t = squaredLength == 0 ? 0 : Math.clamp(((px - ax[i]) * ex + (py - ay[i]) * ey) / squaredLength, 0, 1);
        double dx = px - (ax[i] + t * ex);
        double dy = py - (ay[i] + t * ey);
        double off = dx * dx + dy * dy;
        if (off > SNAP_METERS * SNAP_METERS) {
            return Double.POSITIVE_INFINITY;
        }
        return fromMeters[i] + t * lengthMeters[i] + Math.sqrt(off);
    }

    private void set(int i, double fromLat, double fromLon, double toLat, double toLon, double from, double length) {
        ax[i] = x(fromLon);
        ay[i] = y(fromLat);
        bx[i] = x(toLon);
        by[i] = y(toLat);
        fromMeters[i] = from;
        lengthMeters[i] = Math.max(0, length);
    }

    private WalkingTree indexed() {
        return new WalkingTree(this, Grid.of(ax, ay, bx, by));
    }

    private double x(double lon) {
        return (lon - originLon) * metersPerDegreeLon;
    }

    private double y(double lat) {
        return (lat - originLat) * METERS_PER_DEGREE;
    }

    /**
     * Edges bucketed by the {@link #SNAP_METERS} cells their bounding box covers, as plain
     * arrays: the edges of cell c are {@code edges[start[c] .. start[c + 1])}. An edge within
     * 75 m of a point has a point of its own within 75 m, so in one of the 3×3 cells around it.
     */
    private record Grid(int minCol, int minRow, int cols, int rows, int[] start, int[] edges) {

        static Grid of(double[] ax, double[] ay, double[] bx, double[] by) {
            int n = ax.length;
            if (n == 0) {
                return new Grid(0, 0, 1, 1, new int[2], new int[0]);
            }
            int minCol = Integer.MAX_VALUE;
            int minRow = Integer.MAX_VALUE;
            int maxCol = Integer.MIN_VALUE;
            int maxRow = Integer.MIN_VALUE;
            for (int i = 0; i < n; i++) {
                minCol = Math.min(minCol, cell(Math.min(ax[i], bx[i])));
                minRow = Math.min(minRow, cell(Math.min(ay[i], by[i])));
                maxCol = Math.max(maxCol, cell(Math.max(ax[i], bx[i])));
                maxRow = Math.max(maxRow, cell(Math.max(ay[i], by[i])));
            }
            int cols = maxCol - minCol + 1;
            int rows = maxRow - minRow + 1;
            int[] start = new int[cols * rows + 1];
            forEachCell(ax, ay, bx, by, minCol, minRow, cols, (cellIndex, edge) -> start[cellIndex + 1]++);
            for (int c = 0; c < cols * rows; c++) {
                start[c + 1] += start[c];
            }
            int[] edges = new int[start[cols * rows]];
            int[] next = start.clone();
            forEachCell(ax, ay, bx, by, minCol, minRow, cols, (cellIndex, edge) -> edges[next[cellIndex]++] = edge);
            return new Grid(minCol, minRow, cols, rows, start, edges);
        }

        /** The lowest cost over edges in the 3×3 cells around (px, py). */
        double nearbyEdges(double px, double py, IntToDoubleFunction cost) {
            int col = cell(px) - minCol;
            int row = cell(py) - minRow;
            double best = Double.POSITIVE_INFINITY;
            for (int r = Math.max(0, row - 1); r <= Math.min(rows - 1, row + 1); r++) {
                for (int c = Math.max(0, col - 1); c <= Math.min(cols - 1, col + 1); c++) {
                    int cellIndex = r * cols + c;
                    for (int k = start[cellIndex]; k < start[cellIndex + 1]; k++) {
                        best = Math.min(best, cost.applyAsDouble(edges[k]));
                    }
                }
            }
            return best;
        }

        private interface CellVisitor {
            void visit(int cellIndex, int edge);
        }

        private static void forEachCell(double[] ax, double[] ay, double[] bx, double[] by, int minCol, int minRow,
                                        int cols, CellVisitor visitor) {
            for (int i = 0; i < ax.length; i++) {
                for (int r = cell(Math.min(ay[i], by[i])); r <= cell(Math.max(ay[i], by[i])); r++) {
                    for (int c = cell(Math.min(ax[i], bx[i])); c <= cell(Math.max(ax[i], bx[i])); c++) {
                        visitor.visit((r - minRow) * cols + (c - minCol), i);
                    }
                }
            }
        }

        private static int cell(double metres) {
            return (int) Math.floor(metres / SNAP_METERS);
        }
    }
}
