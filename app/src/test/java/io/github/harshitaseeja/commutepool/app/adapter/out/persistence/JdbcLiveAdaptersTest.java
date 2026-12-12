package io.github.harshitaseeja.commutepool.app.adapter.out.persistence;

import io.github.harshitaseeja.commutepool.app.PostgresContainer;
import io.github.harshitaseeja.commutepool.application.LateStarts;
import io.github.harshitaseeja.commutepool.application.PrivacyZones;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.Trip;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.Vertex;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "commute-pool.scheduling.enabled=false")
@Import(PostgresContainer.class)
class JdbcLiveAdaptersTest {

    @Autowired
    PrivacyZones zones;

    @Autowired
    LateStarts lateStarts;

    @Autowired
    Trips trips;

    @Test
    void zonesComeBackInTheOrderAdded() {
        DriverId driver = new DriverId(UUID.randomUUID());
        PrivacyZone home = new PrivacyZone(new GeoPoint(12.91, 77.64), 512.5);
        PrivacyZone office = new PrivacyZone(new GeoPoint(12.93, 77.69), 433);

        zones.add(driver, home);
        zones.add(driver, office);

        assertThat(zones.of(driver)).containsExactly(home, office);
        assertThat(zones.of(new DriverId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void lateStartsAreDueOnceAndOnlyUntilStarted() {
        Instant departure = Instant.now().plus(Duration.ofDays(3_000)).truncatedTo(ChronoUnit.SECONDS);
        Trip late = trip(departure);
        Trip started = trip(departure.plusSeconds(60));
        trips.addIfAbsent(late);
        trips.addIfAbsent(started);
        trips.markStarted(started.id(), departure.plusSeconds(60));
        Instant from = departure.minusSeconds(1);
        Instant to = departure.plusSeconds(600);

        assertThat(lateStarts.dueForReminder(from, to, 10)).extracting(LateStarts.LateStart::trip).containsExactly(late.id());
        assertThat(lateStarts.markReminded(late.id())).isTrue();
        assertThat(lateStarts.markReminded(late.id())).as("only once").isFalse();
        assertThat(lateStarts.dueForReminder(from, to, 10)).isEmpty();
    }

    private static Trip trip(Instant departure) {
        Route route = Route.densify(List.of(new Vertex(new GeoPoint(12.95, 77.60), 0), new Vertex(new GeoPoint(12.95, 77.62), 216)),
                50, p -> true);
        return Trip.publish(new TripId(UUID.randomUUID()), new DriverId(UUID.randomUUID()), route, departure, 2);
    }
}
