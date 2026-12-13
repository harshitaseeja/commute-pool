package io.github.harshitaseeja.commutepool.app.adapter.in.web;

import io.github.harshitaseeja.commutepool.application.SearchRides;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.geo.PathSimplifier;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.RideQuery;
import io.github.harshitaseeja.commutepool.matching.SearchSettings;
import io.github.harshitaseeja.commutepool.trip.RoutePoint;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.ConcurrencyLimit.ThrottlePolicy;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Riders search for rides. The first search needs only start, destination and leave time; the
 * other parameters are the tweaks offered after the first results (framing §5).
 *
 * <p>Responses show the pickup, the drop and the road between them (what the rider sees from the
 * car anyway), never the driver's start or the rest of the route (privacy, framing §8.3, ADR-0011).
 */
@RestController
class RideSearchController {

    /**
     * A pickup or drop: the stop number to book with (not the route index: {@link StopNumbers}),
     * where it is, and when the driver is due.
     */
    record Stop(int index, double lat, double lon, Instant eta) {
        static Stop of(StopNumbers numbers, TripId trip, RoutePoint p, Instant eta) {
            return new Stop(numbers.toPublic(trip, p.index()), p.point().lat(), p.point().lon(), eta);
        }
    }

    /**
     * Points of the ride path a map wouldn't miss are dropped if within this of the line kept: a
     * few metres, under a road's width, so the line still follows the road at street zoom.
     */
    static final double PATH_TOLERANCE_METERS = 5;

    /**
     * One result card: match %, km left and walk metres side by side (framing §6.2), and the road
     * from pickup to drop as an encoded polyline ({@link Polyline}) for the map.
     */
    record OfferResponse(UUID tripId, Stop pickup, Stop drop, int walkMeters, int walkMinutes, int matchPercent,
                         double kmLeft, double score, String path) {
        static OfferResponse of(StopNumbers numbers, Offer o) {
            return new OfferResponse(o.tripId().value(), Stop.of(numbers, o.tripId(), o.pickup(), o.pickupEta()),
                    Stop.of(numbers, o.tripId(), o.drop(), o.dropEta()),
                    (int) Math.round(o.walk().meters()), (int) Math.ceil(o.walk().duration().toSeconds() / 60.0),
                    (int) Math.round(o.matchFraction() * 100), Math.round(o.remainingMeters() / 100.0) / 10.0,
                    o.rankScore(), Polyline.encode(PathSimplifier.simplify(o.ridePath(), PATH_TOLERANCE_METERS)));
        }
    }

    /**
     * The offers, and why the trips checked didn't match (for "why no rides?"). Trips skipped could
     * not have beaten the offers shown (ADR-0008).
     */
    record SearchResponse(List<OfferResponse> offers, int tripsConsidered, int tripsSkipped,
                          Map<String, Integer> rejections) {
    }

    private final SearchRides searchRides;
    private final StopNumbers stopNumbers;

    RideSearchController(SearchRides searchRides, StopNumbers stopNumbers) {
        this.searchRides = searchRides;
        this.stopNumbers = stopNumbers;
    }

    /**
     * At most {@code commute-pool.search.max-concurrent} searches run at once; the next one is
     * refused at once with a 503 and {@code Retry-After} ({@link ApiErrors}) instead of joining a
     * queue in which every search slows down together (experiment 002, ADR-0007).
     */
    @GetMapping("/rides")
    @ConcurrencyLimit(limitString = "${commute-pool.search.max-concurrent}", policy = ThrottlePolicy.REJECT)
    public SearchResponse search(@RequestParam double fromLat, @RequestParam double fromLon,
                          @RequestParam double toLat, @RequestParam double toLon,
                          @RequestParam Instant leaveAt,
                          @RequestParam(required = false) Double radiusMeters,
                          @RequestParam(required = false) Integer earlierMinutes,
                          @RequestParam(required = false) Integer laterMinutes,
                          @RequestParam(required = false) Integer minMatchPercent,
                          @RequestParam(required = false) Integer seats) {
        SearchSettings settings = settings(radiusMeters, earlierMinutes, laterMinutes, minMatchPercent, seats);
        RideQuery query = new RideQuery(new GeoPoint(fromLat, fromLon), new GeoPoint(toLat, toLon), leaveAt, settings);
        SearchRides.Result result = searchRides.search(query);
        Map<String, Integer> rejections = new TreeMap<>();
        result.rejections().forEach((reason, count) -> rejections.put(reason.name(), count));
        return new SearchResponse(result.offers().stream().map(o -> OfferResponse.of(stopNumbers, o)).toList(),
                result.tripsConsidered(), result.tripsSkipped(), rejections);
    }

    /** The defaults, with whichever tweaks the rider sent. */
    private static SearchSettings settings(Double radiusMeters, Integer earlierMinutes, Integer laterMinutes,
                                           Integer minMatchPercent, Integer seats) {
        SearchSettings s = SearchSettings.defaults();
        if (radiusMeters != null) {
            s = s.withRadius(radiusMeters);
        }
        if (earlierMinutes != null || laterMinutes != null) {
            s = s.withWindow(earlierMinutes == null ? s.earlierBy() : Duration.ofMinutes(earlierMinutes),
                    laterMinutes == null ? s.laterBy() : Duration.ofMinutes(laterMinutes));
        }
        if (minMatchPercent != null) {
            s = s.withMinMatch(minMatchPercent / 100.0);
        }
        if (seats != null) {
            s = s.withSeats(seats);
        }
        return s;
    }
}
