package io.github.harshitaseeja.commutepool.simulator.routing;

import io.github.harshitaseeja.commutepool.simulator.sampling.Point;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The car route between two points from a local GraphHopper server (ADR-0006): its fastest route,
 * with a free-flow time at every vertex.
 */
public final class GraphHopper {

    /**
     * GraphHopper's reasons that mean "this pair of points can't be routed": a sampled point off
     * the map, away from any road, or on a road cut off from the other. Anything else (a wrong
     * profile, a server error) is our mistake, and fails the run.
     */
    static final Set<String> UNROUTABLE = Set.of(
            "com.graphhopper.util.exceptions.PointOutOfBoundsException",
            "com.graphhopper.util.exceptions.PointNotFoundException",
            "com.graphhopper.util.exceptions.ConnectionNotFoundException");

    /** The part of GraphHopper's /route response we use. */
    record Response(List<Path> paths) {
    }

    record Path(Points points, Map<String, List<List<Object>>> details) {
    }

    record Points(List<List<Double>> coordinates) {
    }

    record Error(String message, List<Hint> hints) {
    }

    record Hint(String details) {
    }

    private final RestClient client;

    public GraphHopper(RestClient client) {
        this.client = client;
    }

    /**
     * The route, or empty if GraphHopper says the points can't be routed or the route has no length.
     *
     * @throws HttpClientErrorException for any other client error, e.g. a misconfigured request
     */
    public Optional<List<TimedPoint>> route(Point from, Point to) {
        try {
            Response response = client.get()
                    .uri("/route?profile=car&points_encoded=false&instructions=false&details=time"
                            + "&details=road_environment&details=road_class&point={from}&point={to}",
                            latLon(from), latLon(to))
                    .retrieve()
                    .body(Response.class);
            Path path = response.paths().getFirst();
            List<List<Number>> spans = numbers(path.details().get("time"));
            if (spans.isEmpty()) {
                return Optional.empty(); // both points snapped to the same spot: a trip of zero length
            }
            List<TimedPoint> timed = RouteTimes.timed(path.points().coordinates(), spans);
            return Optional.of(StopRules.apply(timed, path.details().getOrDefault("road_environment", List.of()),
                    path.details().getOrDefault("road_class", List.of())));
        } catch (HttpClientErrorException e) {
            if (isUnroutable(e)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** GraphHopper's detail spans as numbers (Jackson read them as untyped values). */
    private static List<List<Number>> numbers(List<List<Object>> spans) {
        return spans.stream().map(span -> span.stream().map(v -> (Number) v).toList()).toList();
    }

    private static boolean isUnroutable(HttpClientErrorException e) {
        Error error = e.getResponseBodyAs(Error.class);
        return error != null && error.hints() != null
                && error.hints().stream().anyMatch(h -> UNROUTABLE.contains(h.details()));
    }

    private static String latLon(Point p) {
        return String.format(Locale.ROOT, "%.6f,%.6f", p.lat(), p.lon());
    }
}
