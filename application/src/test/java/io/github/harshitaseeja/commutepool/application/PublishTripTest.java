package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static io.github.harshitaseeja.commutepool.application.Fixtures.CLOCK;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;
import static io.github.harshitaseeja.commutepool.application.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublishTripTest {

    private final FakeTransactions transactions = new FakeTransactions();
    private final InMemoryTrips trips = new InMemoryTrips(transactions);
    private final PublishTrip publishTrip = new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, CLOCK);

    @Test
    void storesTheTripWithItsRouteDensified() {
        TripId id = Fixtures.tripId();

        PublishTrip.Result result = publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, EASTBOUND, DEPARTURE, 3));

        assertThat(result.created()).isTrue();
        assertThat(trips.findById(id, NOW)).hasValueSatisfying(t -> {
            assertThat(t.seatCapacity()).isEqualTo(3);
            assertThat(t.route().points()).hasSize(218); // ~10.8 km in pieces of at most 50 m
        });
        assertThat(transactions.count).isEqualTo(1);
    }

    @Test
    void publishingTheSameTripAgainIsARetry() {
        PublishTrip.Command command = new PublishTrip.Command(Fixtures.tripId(), Fixtures.DRIVER, EASTBOUND, DEPARTURE, 3);
        publishTrip.publish(command);

        assertThat(publishTrip.publish(command).created()).isFalse();
    }

    @Test
    void reusingAnIdForADifferentTripIsRefused() {
        TripId id = Fixtures.tripId();
        publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, EASTBOUND, DEPARTURE, 3));

        assertThatThrownBy(() -> publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, EASTBOUND, DEPARTURE, 2)))
                .isInstanceOf(TripIdInUseException.class);
    }

    @Test
    void departureIsKeptToTheSecondSoARetryMatchesWhatWasStored() {
        TripId id = Fixtures.tripId();
        Instant precise = DEPARTURE.plusNanos(123_456_789);

        assertThat(publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, EASTBOUND, precise, 3)).trip().departure())
                .isEqualTo(DEPARTURE);
        assertThat(publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, EASTBOUND, precise, 3)).created()).isFalse();
    }

    @Test
    void routesLongerThanSearchCanSeeAreRefused() {
        List<Vertex> slow = List.of(EASTBOUND.getFirst(),
                new Vertex(EASTBOUND.getLast().point(), PublishTrip.MAX_FREE_FLOW.toSeconds() + 1));

        assertThatThrownBy(() -> publishTrip.publish(new PublishTrip.Command(Fixtures.tripId(), Fixtures.DRIVER, slow, DEPARTURE, 3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void departureInThePastIsRefused() {
        assertThatThrownBy(() -> publishTrip.publish(
                new PublishTrip.Command(Fixtures.tripId(), Fixtures.DRIVER, EASTBOUND, NOW.minusSeconds(1), 3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRouteThatLeavesTheServiceAreaIsRefusedAndNothingIsStored() {
        List<Vertex> toMysuru = List.of(new Vertex(new GeoPoint(12.95, 77.60), 0), new Vertex(new GeoPoint(12.30, 76.64), 6_000));
        TripId id = Fixtures.tripId();

        assertThatThrownBy(() -> publishTrip.publish(new PublishTrip.Command(id, Fixtures.DRIVER, toMysuru, DEPARTURE, 3)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("service area");
        assertThat(trips.findById(id, NOW)).isEmpty();
    }
}
