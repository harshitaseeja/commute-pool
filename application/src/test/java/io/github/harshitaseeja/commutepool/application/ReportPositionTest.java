package io.github.harshitaseeja.commutepool.application;

import io.github.harshitaseeja.commutepool.driver.DriverId;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import io.github.harshitaseeja.commutepool.live.LiveEvent;
import io.github.harshitaseeja.commutepool.live.PrivacyZone;
import io.github.harshitaseeja.commutepool.trip.NotTheDriverException;
import io.github.harshitaseeja.commutepool.trip.Route;
import io.github.harshitaseeja.commutepool.trip.TripId;
import io.github.harshitaseeja.commutepool.trip.TripRuleException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static io.github.harshitaseeja.commutepool.application.Fixtures.DRIVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportPositionTest {

    private final LiveTripsFixture f = new LiveTripsFixture();
    private Route route;

    /** Starts, then lets 10 minutes pass: by then the car could be anywhere on the route. */
    private void start() {
        f.startTrip.start(f.tripId, DRIVER);
        route = f.registry.find(f.tripId).orElseThrow().route();
        f.clock.advance(Duration.ofMinutes(10));
    }

    private ReportPosition.Result reportAt(int index, Instant at) {
        return f.reportPosition.report(f.tripId, DRIVER, route.position(index), at);
    }

    @Test
    void beforeTheStartReportsAreRefused() {
        GeoPoint somewhere = new GeoPoint(12.95, 77.65);
        assertThatThrownBy(() -> f.reportPosition.report(f.tripId, DRIVER, somewhere, f.clock.instant()))
                .isInstanceOf(TripRuleException.class);
    }

    @Test
    void storesTheFixAndPublishesItOutsideTheZones() {
        start();
        Instant at = f.clock.instant();

        ReportPosition.Result result = reportAt(100, at);

        assertThat(result).isEqualTo(new ReportPosition.Result(true, 100, false));
        assertThat(f.positions.latest(f.tripId).orElseThrow().point()).isEqualTo(route.position(100));
        assertThat(f.feed.of(LiveEvent.Moved.class)).containsExactly(new LiveEvent.Moved(f.tripId, at, 100, route.position(100)));
    }

    @Test
    void insideAZoneThePositionNeverLeaves() {
        start();
        f.zones.byDriver.clear();
        f.zones.add(DRIVER, new PrivacyZone(route.position(0), 500));
        // The registry already holds this trip's zones: a fresh one reads the new zone.
        LiveTripsFixture fresh = f;
        LiveTripRegistry registry = new LiveTripRegistry(fresh.trips, fresh.zones,
                io.github.harshitaseeja.commutepool.matching.TrafficModel.EMPTY_ROADS, fresh.clock, 10);
        ReportPosition report = new ReportPosition(registry, fresh.positions, fresh.feed,
                io.github.harshitaseeja.commutepool.geo.ServiceArea.BENGALURU, fresh.clock);

        ReportPosition.Result result = report.report(f.tripId, DRIVER, route.position(3), f.clock.instant());

        assertThat(result.hidden()).isTrue();
        LiveEvent.Moved moved = f.feed.of(LiveEvent.Moved.class).getLast();
        assertThat(moved.shownPosition()).isEmpty();
        assertThat(moved.progressIndex()).isEqualTo(3);
    }

    @Test
    void onlyTheDriverReports() {
        start();
        assertThatThrownBy(() -> f.reportPosition.report(f.tripId, new DriverId(UUID.randomUUID()), route.position(5),
                f.clock.instant())).isInstanceOf(NotTheDriverException.class);
    }

    @Test
    void outOfOrderAndStaleReportsAreDropped() {
        start();
        Instant now = f.clock.instant();
        reportAt(50, now);

        assertThat(reportAt(60, now.minusSeconds(5)).accepted()).as("older than the latest").isFalse();
        assertThat(reportAt(60, now).accepted()).as("same time as the latest").isFalse();
        f.clock.advance(Duration.ofMinutes(10));
        assertThat(reportAt(60, f.clock.instant().minus(ReportPosition.TOO_OLD).minusSeconds(1)).accepted())
                .as("too old").isFalse();
        assertThat(f.feed.of(LiveEvent.Moved.class)).hasSize(1);
    }

    @Test
    void reportsFromTheFutureAreInvalid() {
        start();
        Instant future = f.clock.instant().plus(ReportPosition.CLOCK_SKEW).plusSeconds(1);

        assertThatThrownBy(() -> reportAt(5, future)).isInstanceOf(IllegalArgumentException.class);
        assertThat(reportAt(5, f.clock.instant().plus(ReportPosition.CLOCK_SKEW)).accepted()).isTrue();
    }

    @Test
    void positionsOutsideTheServiceAreaAreInvalid() {
        start();
        assertThatThrownBy(() -> f.reportPosition.report(f.tripId, DRIVER, new GeoPoint(28.6, 77.2), f.clock.instant()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void progressNeverGoesBack() {
        start();
        Instant now = f.clock.instant();
        reportAt(120, now);

        assertThat(reportAt(80, now.plusSeconds(10)).progressIndex()).isEqualTo(120);
    }

    @Test
    void aNonsenseAccuracyIsInvalid() {
        start();
        assertThatThrownBy(() -> f.reportPosition.report(f.tripId, DRIVER, route.position(5), f.clock.instant(), Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> f.reportPosition.report(f.tripId, DRIVER, route.position(5), f.clock.instant(), -1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reportsToATripThatIsNotLiveDontLoadItEveryTime() {
        TripId unknown = Fixtures.tripId();
        int loadsBefore = f.trips.findByIdCalls;
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> f.reportPosition.report(unknown, DRIVER, new GeoPoint(12.95, 77.65), f.clock.instant()))
                    .isInstanceOf(TripRuleException.class);
        }
        assertThat(f.trips.findByIdCalls - loadsBefore).isEqualTo(1);
    }

    @Test
    void vagueFixesAndJumpsAreDropped() {
        start();
        Instant now = f.clock.instant();
        reportAt(40, now);
        GeoPoint next = route.position(42);

        assertThat(f.reportPosition.report(f.tripId, DRIVER, next, now.plusSeconds(10),
                ReportPosition.WORST_ACCURACY_METERS + 1).accepted()).as("too vague").isFalse();
        assertThat(reportAt(140, now.plusSeconds(10)).accepted()).as("5 km in 10 s").isFalse();
        assertThat(f.reportPosition.report(f.tripId, DRIVER, next, now.plusSeconds(10),
                ReportPosition.WORST_ACCURACY_METERS).accepted()).isTrue();
    }
}
