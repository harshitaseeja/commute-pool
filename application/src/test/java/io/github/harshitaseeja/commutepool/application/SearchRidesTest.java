package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.matching.Offer;
import io.github.harshitaseeja.commutepool.matching.Rejection;
import io.github.harshitaseeja.commutepool.matching.RideQuery;
import io.github.harshitaseeja.commutepool.matching.SearchSettings;
import io.github.harshitaseeja.commutepool.matching.StraightLineWalking;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.matching.TripMatcher;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static io.github.harshitaseeja.commutepool.application.Fixtures.CLOCK;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;
import static io.github.harshitaseeja.commutepool.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;

class SearchRidesTest {

    private static final GeoPoint HOME = new GeoPoint(12.951, 77.62);
    private static final GeoPoint OFFICE = new GeoPoint(12.951, 77.69);
    private static final Instant LEAVE_0832 = Instant.parse("2026-12-14T03:02:00Z");

    private final FakeTransactions transactions = new FakeTransactions();
    private final InMemoryTrips trips = new InMemoryTrips(transactions);
    private final PublishTrip publish = new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, CLOCK);
    private final SearchRides search = new SearchRides(trips,
            TripMatcher.v1(StraightLineWalking.withDetour(1.0), TrafficModel.EMPTY_ROADS), CLOCK);

    private void publish(List<Vertex> route, Instant departure) {
        publish.publish(new PublishTrip.Command(Fixtures.tripId(), route, departure, 3));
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
        assertThat(trips.lastEarliest).isEqualTo(LEAVE_0832.minus(Duration.ofMinutes(15)));
        // A 1 km walk at the slowest pace, then up to 30 min late.
        assertThat(trips.lastLatest).isEqualTo(LEAVE_0832.plusSeconds(1_250).plus(Duration.ofMinutes(30)));
    }

    @Test
    void neverLooksForPickupsInThePast() {
        RideQuery leftLastNight = new RideQuery(HOME, OFFICE, NOW.minus(Duration.ofHours(8)), SearchSettings.defaults());
        search.search(leftLastNight);
        assertThat(trips.lastEarliest).isEqualTo(NOW);
    }

    @Test
    void returnsAtMostTheBestTwenty() {
        for (int i = 0; i < 25; i++) {
            publish(EASTBOUND, DEPARTURE.minusSeconds(i * 10L));
        }
        assertThat(search.search(query()).offers()).hasSize(SearchRides.MAX_OFFERS);
    }
}
