package io.github.harshitaseeja.commutepool.live;

import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.trip.Route;

/**
 * How far along its route the car is, from a GPS fix: the route point nearest the fix, never
 * going backwards, nor further than the car could have driven (ADR-0010).
 *
 * <p>A deliberately simple map matcher. It looks first in a window just ahead of the last known
 * point, so a route that passes the same place twice (an ORR U-turn) moves on to the nearer
 * pass, not back to the earlier one; only if nothing there is close does it look at the rest of
 * the route (after a long GPS gap). A fix far from every point (a detour, a bad fix) leaves the
 * progress where it was. Production map matchers use a hidden Markov model over the road graph;
 * we only need "which point of this one polyline", which nearest-ahead answers.
 */
public final class RouteProgress {

    /** Look this far ahead first: ~3 minutes at city speeds, far more than one 10 s report. */
    public static final double LOOKAHEAD_METERS = 3_000;
    /** A fix further than this from every route point is off the route. */
    public static final double OFF_ROUTE_METERS = 200;
    /** The car can't have gone further along the route than this speed allows, plus {@link #SLACK_METERS}. */
    public static final double FASTEST_METERS_PER_SECOND = 40;
    public static final double SLACK_METERS = 500;

    private RouteProgress() {
    }

    /**
     * The index of the route point the car is at, given it was at {@code lastIndex}
     * {@code secondsSince} seconds ago. Never further ahead than the car could have driven, so a
     * detour near a later pass of a self-crossing route can't jump the progress there (and end
     * riders' streams early: review of M2).
     *
     * @return at least {@code lastIndex}
     */
    public static int advance(Route route, int lastIndex, GeoPoint fix, double secondsSince) {
        if (lastIndex < 0 || lastIndex > route.lastIndex()) {
            throw new IllegalArgumentException("index outside the route: " + lastIndex);
        }
        double from = route.point(lastIndex).offsetMeters();
        double reachable = from + Math.max(0, secondsSince) * FASTEST_METERS_PER_SECOND + SLACK_METERS;
        int inWindow = nearest(route, lastIndex, fix, Math.min(from + LOOKAHEAD_METERS, reachable));
        if (inWindow >= 0) {
            return inWindow;
        }
        int further = nearest(route, lastIndex, fix, reachable);
        return further >= 0 ? further : lastIndex;
    }

    /** The nearest point from {@code from} up to {@code untilOffset} within OFF_ROUTE_METERS, or -1. */
    private static int nearest(Route route, int from, GeoPoint fix, double untilOffset) {
        int best = -1;
        double bestMeters = OFF_ROUTE_METERS;
        for (int i = from; i <= route.lastIndex() && route.point(i).offsetMeters() <= untilOffset; i++) {
            double meters = Distance.meters(route.position(i), fix);
            if (meters <= bestMeters) {
                best = i;
                bestMeters = meters;
            }
        }
        return best;
    }
}
