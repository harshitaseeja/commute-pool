package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import io.github.harshitaseeja.commutepool.trip.TripId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DEPARTURE;
import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static io.github.harshitaseeja.commutepool.application.Fixtures.EASTBOUND;
import static org.assertj.core.api.Assertions.assertThat;

class PurgeOldTripsTest {

    private final FakeTransactions transactions = new FakeTransactions();
    private final InMemoryTrips trips = new InMemoryTrips(transactions);

    private TripId publish(Duration later) {
        TripId id = Fixtures.tripId();
        new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, ServiceArea.BENGALURU, Fixtures.CLOCK)
                .publish(new PublishTrip.Command(id, DRIVER, EASTBOUND, DEPARTURE.plus(later), 2));
        return id;
    }

    @Test
    void deletesOnlyTripsThatLeftLongerAgoThanKept() {
        TripId old = publish(Duration.ZERO);
        TripId recent = publish(Duration.ofHours(30));
        Clock twoDaysOn = Clock.fixed(DEPARTURE.plus(Duration.ofDays(2)), ZoneOffset.UTC);

        int deleted = new PurgeOldTrips(trips, Duration.ofDays(1), twoDaysOn).run();

        assertThat(deleted).isEqualTo(1);
        assertThat(trips.findById(old, DEPARTURE)).isEmpty();
        assertThat(trips.findById(recent, DEPARTURE)).isPresent();
    }
}
