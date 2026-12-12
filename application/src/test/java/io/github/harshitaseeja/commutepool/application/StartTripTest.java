package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.trip.NotTheDriverException;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartTripTest {

    private final LiveTripsFixture f = new LiveTripsFixture();

    @Test
    void startingStoresTheStartAndTellsWatchers() {
        f.clock.advance(Duration.ofMinutes(7));

        StartTrip.Result result = f.startTrip.start(f.tripId, DRIVER);

        assertThat(result.started()).isTrue();
        assertThat(result.startedAt()).isEqualTo(DEPARTURE.plus(Duration.ofMinutes(7)));
        assertThat(f.trips.findById(f.tripId, DEPARTURE).orElseThrow().expectedDeparture()).isEqualTo(result.startedAt());
        assertThat(f.feed.of(LiveEvent.Started.class)).containsExactly(new LiveEvent.Started(f.tripId, result.startedAt()));
        assertThat(f.registry.find(f.tripId)).isPresent();
    }

    @Test
    void drawsAZoneForEachEndOfTheRoute() {
        f.startTrip.start(f.tripId, DRIVER);

        var route = f.trips.findById(f.tripId, DEPARTURE).orElseThrow().route();
        assertThat(f.zones.locks).as("zones drawn under the driver's lock").isEqualTo(1);
        assertThat(f.zones.of(DRIVER)).hasSize(2)
                .anyMatch(z -> z.shields(route.position(0)))
                .anyMatch(z -> z.shields(route.position(route.lastIndex())));
    }

    @Test
    void aRetryStartsNothingNewAndDrawsNoNewZones() {
        StartTrip.Result first = f.startTrip.start(f.tripId, DRIVER);
        f.clock.advance(Duration.ofSeconds(20));

        StartTrip.Result retry = f.startTrip.start(f.tripId, DRIVER);

        assertThat(retry.started()).isFalse();
        assertThat(retry.startedAt()).isEqualTo(first.startedAt());
        assertThat(f.zones.locks).as("zones drawn under the driver's lock").isEqualTo(1);
        assertThat(f.zones.of(DRIVER)).hasSize(2);
    }

    @Test
    void reusesTheDriversZonesOnTheNextTrip() {
        f.startTrip.start(f.tripId, DRIVER);
        var tomorrow = Fixtures.tripId();
        f.clock.set(Fixtures.NOW);
        new PublishTrip(f.trips, f.transactions, io.github.harshitaseeja.commutepool.trip.StopPolicy.ANYWHERE,
                io.github.harshitaseeja.commutepool.geo.ServiceArea.BENGALURU, f.clock)
                .publish(new PublishTrip.Command(tomorrow, DRIVER, Fixtures.EASTBOUND, DEPARTURE.plus(Duration.ofDays(1)), 2));
        f.clock.set(DEPARTURE.plus(Duration.ofDays(1)));
        var before = f.zones.of(DRIVER);

        f.startTrip.start(tomorrow, DRIVER);

        assertThat(f.zones.of(DRIVER)).isEqualTo(before);
    }

    @Test
    void anotherDriverCannotStartIt() {
        assertThatThrownBy(() -> f.startTrip.start(f.tripId, new DriverId(UUID.randomUUID())))
                .isInstanceOf(NotTheDriverException.class);
        assertThat(f.feed.published).isEmpty();
        assertThat(f.zones.byDriver).isEmpty();
    }

    @Test
    void tooEarlyIsRefused() {
        f.clock.set(DEPARTURE.minus(Duration.ofHours(1)));

        assertThatThrownBy(() -> f.startTrip.start(f.tripId, DRIVER)).isInstanceOf(TripRuleException.class);
        assertThat(f.registry.find(f.tripId)).isEmpty();
    }

    @Test
    void anUnknownTripIsNotFound() {
        assertThatThrownBy(() -> f.startTrip.start(Fixtures.tripId(), DRIVER)).isInstanceOf(TripNotFoundException.class);
    }

    @Test
    void zonesAreNeverCentredOnTheirPlace() {
        f.startTrip.start(f.tripId, DRIVER);
        var route = f.trips.findById(f.tripId, DEPARTURE).orElseThrow().route();

        assertThat(f.zones.of(DRIVER)).extracting(PrivacyZone::centre)
                .doesNotContain(route.position(0), route.position(route.lastIndex()));
    }
}
