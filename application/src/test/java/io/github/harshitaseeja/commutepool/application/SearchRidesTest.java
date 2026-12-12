package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.Distance;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.Rejection;
import io.github.harshitaseeja.commutepool.matching.RideQuery;
import io.github.harshitaseeja.commutepool.matching.SearchSettings;
import io.github.harshitaseeja.commutepool.matching.StraightLineWalking;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.matching.TripMatcher;
import io.github.harshitaseeja.commutepool.rider.RiderId;
import io.github.harshitaseeja.commutepool.trip.BookingId;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.SeatInterval;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.CLOCK;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;
import static io.github.harshitaseeja.commutepool.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchRidesTest {

    private static final GeoPoint HOME = new GeoPoint(12.951, 77.62);
    private static final GeoPoint OFFICE = new GeoPoint(12.951, 77.69);
    private static final Instant LEAVE_0832 = Instant.parse("2026-12-14T03:02:00Z");

    private final FakeTransactions transactions = new FakeTransactions();
    private final InMemoryTrips trips = new InMemoryTrips(transactions);
    private final PublishTrip publish = new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, CLOCK);
    private static final Duration BUDGET = Duration.ofSeconds(2);
    private static final TripMatcher MATCHER = TripMatcher.v1(StraightLineWalking.withDetour(1.0), TrafficModel.EMPTY_ROADS);
    private final SearchRides search = new SearchRides(trips, MATCHER, ServiceArea.BENGALURU, BUDGET, CLOCK);

    private void publish(List<Vertex> route, Instant departure) {
        publish.publish(new PublishTrip.Command(Fixtures.tripId(), Fixtures.DRIVER, route, departure, 3));
    }

    private static RideQuery query() {
        return new RideQuery(HOME, OFFICE, LEAVE_0832, SearchSettings.defaults());
    }

    @Test
    void offersComeBestFirstAndRejectionsAreCounted() {
        publish(EASTBOUND, DEPARTURE);
        publish(EASTBOUND, DEPARTURE.minusSeconds(60)); // passes a minute earlier: also fine
        publish(EASTBOUND.reversed().stream()
                .map(v -> new Vertex(v.point(), 1_083.7 - v.freeFlowSeconds())).toList(), DEPARTURE); // westbound

        SearchRides.Result result = search.search(query());

        assertThat(result.tripsConsidered()).isEqualTo(3);
        assertThat(result.offers()).hasSize(2).isSortedAccordingTo(Offer.BEST_FIRST);
        assertThat(result.rejections()).containsEntry(Rejection.NOT_TOWARDS_DESTINATION, 1);
    }

    @Test
    void asksOnlyForTripsThatCouldBeAtAPickupInTheRidersWindow() {
        search.search(query());

        // The window opens 08:17 (leave − 15 min).
        assertThat(trips.lastFilter.window().earliest()).isEqualTo(LEAVE_0832.minus(Duration.ofMinutes(15)));
        // A 1 km walk at the slowest pace, then up to 30 min late.
        assertThat(trips.lastFilter.window().latest()).isEqualTo(LEAVE_0832.plusSeconds(1_250).plus(Duration.ofMinutes(30)));
    }

    @Test
    void asksOnlyForRoutesThroughBothAreas() {
        search.search(query());

        // Within the 1 km walk of home, and close enough to the office for a 50% match.
        assertThat(trips.lastFilter.pickupArea()).isEqualTo(new Circle(HOME, 1_000));
        assertThat(trips.lastFilter.dropArea()).isEqualTo(new Circle(OFFICE, 0.5 * Distance.meters(HOME, OFFICE)));
    }

    @Test
    void neverConsidersARouteThatMissesThePickupArea() {
        publish(EASTBOUND, DEPARTURE);
        publish(EASTBOUND.stream() // the same road ~2.2 km further north: no pickup within 1 km
                .map(v -> new Vertex(new GeoPoint(v.point().lat() + 0.02, v.point().lon()), v.freeFlowSeconds()))
                .toList(), DEPARTURE);

        SearchRides.Result result = search.search(query());

        assertThat(result.tripsConsidered()).isEqualTo(1);
        assertThat(result.offers()).hasSize(1);
    }

    @Test
    void neverLooksForPickupsInThePast() {
        RideQuery leftThisMorning = new RideQuery(HOME, OFFICE, NOW.minus(Duration.ofMinutes(30)),
                SearchSettings.defaults());
        search.search(leftThisMorning);
        assertThat(trips.lastFilter.window().earliest()).isEqualTo(NOW);
    }

    @Test
    void aWindowThatHasPassedAsksTheStoreNothing() {
        publish(EASTBOUND, DEPARTURE);
        RideQuery leftLastNight = new RideQuery(HOME, OFFICE, NOW.minus(Duration.ofHours(8)), SearchSettings.defaults());

        SearchRides.Result result = search.search(leftLastNight);

        assertThat(result.offers()).isEmpty();
        assertThat(result.tripsConsidered()).isZero();
        assertThat(trips.lastFilter).isNull();
    }

    @Test
    void returnsAtMostTheBestTwenty() {
        for (int i = 0; i < 25; i++) {
            publish(EASTBOUND, DEPARTURE.minusSeconds(i * 10L));
        }
        assertThat(search.search(query()).offers()).hasSize(SearchRides.MAX_OFFERS);
    }

    @Test
    void aSearchFromOrToOutsideTheServiceAreaIsRefusedBeforeAskingTheStore() {
        GeoPoint kolkata = new GeoPoint(22.5726, 88.3639);

        assertThatThrownBy(() -> search.search(new RideQuery(kolkata, OFFICE, LEAVE_0832, SearchSettings.defaults())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("start");
        assertThatThrownBy(() -> search.search(new RideQuery(HOME, kolkata, LEAVE_0832, SearchSettings.defaults())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("destination");
        assertThat(trips.lastFilter).isNull();
    }

    @Test
    void topKGivesExactlyWhatMatchingEveryCandidateGivesWhileLoadingFewer() {
        // 40 parallel eastbound roads, 0 to ~860 m north of the road HOME is beside, leaving a few
        // seconds apart: every one can serve the rider, so the walk alone ranks them.
        for (int i = 0; i < 40; i++) {
            publish(roadNorthBy(i * 0.0002), DEPARTURE.plusSeconds(i * 7L));
        }

        SearchRides.Result result = search.search(query());

        assertThat(result.offers()).containsExactlyElementsOf(bestByMatchingEverything(query()));
        assertThat(result.tripsSkipped()).isPositive();
        assertThat(result.tripsConsidered() + result.tripsSkipped()).isEqualTo(40);
    }

    /**
     * The bound can be loose: a car full from halfway along still has a route that reaches the
     * office. Here the 32 nearest roads (best bounds) only get the rider ~40% of the way; 24 roads
     * a little further away, with free seats, score far higher. Stopping as soon as twenty offers
     * are in hand would return the wrong twenty.
     */
    @Test
    void topKKeepsLoadingWhileACandidateCouldStillBeatTheOffersInHand() {
        RideQuery anyMatch = publishNearbyFullCarsAndFarFreeOnes();

        SearchRides.Result result = search.search(anyMatch);

        assertThat(result.offers()).containsExactlyElementsOf(bestByMatchingEverything(anyMatch));
        assertThat(result.offers()).allSatisfy(o -> assertThat(o.matchFraction()).isGreaterThan(0.9));
    }

    /**
     * 32 roads right beside the rider whose cars are full from halfway (the best bounds, offers
     * scoring ~0.4), and 24 roads a little further away with free seats (offers scoring ~0.9).
     * Returns a query that accepts any match, so all 56 can offer.
     */
    private RideQuery publishNearbyFullCarsAndFarFreeOnes() {
        for (int i = 0; i < 32; i++) {
            Trip fullFromHalfway = Trip.publish(Fixtures.tripId(), Fixtures.DRIVER, route(roadNorthBy(i * 0.0001)), DEPARTURE, 3);
            int halfway = fullFromHalfway.route().lastIndex() / 2;
            fullFromHalfway.book(new BookingId(UUID.randomUUID()), new RiderId(UUID.randomUUID()),
                    new SeatInterval(halfway, fullFromHalfway.route().lastIndex()), 3, Fixtures.PIN, NOW);
            trips.addIfAbsent(fullFromHalfway);
        }
        for (int j = 0; j < 24; j++) {
            publish(roadNorthBy(0.004 + j * 0.0002), DEPARTURE);
        }
        return new RideQuery(HOME, OFFICE, LEAVE_0832, SearchSettings.defaults().withMinMatch(0));
    }

    /** The eastbound road, moved {@code degrees} of latitude north. */
    private static List<Vertex> roadNorthBy(double degrees) {
        return EASTBOUND.stream()
                .map(v -> new Vertex(new GeoPoint(v.point().lat() + degrees, v.point().lon()), v.freeFlowSeconds()))
                .toList();
    }

    private static Route route(List<Vertex> vertices) {
        return Route.densify(vertices, PublishTrip.ROUTE_SPACING_METERS, StopPolicy.ANYWHERE);
    }

    /** The reference answer: every candidate loaded and matched, best twenty kept. */
    private List<Offer> bestByMatchingEverything(RideQuery q) {
        List<Offer> everything = new ArrayList<>();
        trips.findAll(trips.candidates(trips.lastFilter).stream().map(TripCandidate::tripId).toList(), NOW)
                .forEach(t -> {
                    if (MATCHER.match(t, q, NOW) instanceof Offer o) {
                        everything.add(o);
                    }
                });
        everything.sort(Offer.BEST_FIRST);
        assertThat(everything).hasSizeGreaterThan(SearchRides.MAX_OFFERS);
        return everything.subList(0, SearchRides.MAX_OFFERS);
    }

    @Test
    void withFewerOffersThanTheListHoldsEveryCandidateIsLoaded() {
        publish(EASTBOUND, DEPARTURE);
        publish(EASTBOUND, DEPARTURE.minusSeconds(60));

        SearchRides.Result result = search.search(query());

        assertThat(result.tripsConsidered()).isEqualTo(2);
        assertThat(result.tripsSkipped()).isZero();
    }

    /**
     * The loose-bound setup needs two batches. With a clock one second later at every reading and
     * a 1.5 s budget, the first batch starts in time and the second doesn't.
     */
    @Test
    void aSearchThatRunsPastItsBudgetGivesUpBetweenBatches() {
        RideQuery anyMatch = publishNearbyFullCarsAndFarFreeOnes();
        Clock slow = new Clock() {
            private Instant t = NOW;

            @Override
            public Instant instant() {
                t = t.plusSeconds(1);
                return t;
            }

            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }
        };
        SearchRides patient = new SearchRides(trips, MATCHER, ServiceArea.BENGALURU, Duration.ofMillis(1_500), slow);

        assertThatThrownBy(() -> patient.search(anyMatch)).isInstanceOf(SearchTooSlowException.class);
        assertThat(trips.loads).isEqualTo(SearchRides.FIRST_BATCH);
    }

    @Test
    void theBudgetMustBePositive() {
        assertThatThrownBy(() -> new SearchRides(trips, MATCHER, ServiceArea.BENGALURU, Duration.ZERO, CLOCK))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
