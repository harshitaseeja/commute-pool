package io.github.harshitaseeja.commutepool.matching;

import io.github.harshitaseeja.commutepool.geo.Circle;
import io.github.harshitaseeja.commutepool.geo.GeoPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RideQueryTest {

    private static final Instant LEAVE = Instant.parse("2026-12-14T03:00:00Z");
    private static final Instant EARLIER_THAT_NIGHT = Instant.parse("2026-12-14T00:00:00Z");
    private static final RideQuery QUERY = new RideQuery(new GeoPoint(12.95, 77.6), new GeoPoint(12.95, 77.7), LEAVE,
            SearchSettings.defaults()); // 15 min earlier, 30 min later

    @ParameterizedTest(name = "driver at {0} for a rider at the pickup at 03:05 -> {1}")
    @CsvSource({
            "2026-12-14T02:49:59Z, false",
            "2026-12-14T02:50:00Z, true",  // exactly 15 min early
            "2026-12-14T03:05:00Z, true",
            "2026-12-14T03:35:00Z, true",  // exactly 30 min late
            "2026-12-14T03:35:01Z, false"
    })
    void windowIsMeasuredFromWhenTheRiderReachesThePickupAndIncludesItsEdges(Instant eta, boolean accepted) {
        assertThat(QUERY.acceptsPickupAt(eta, Duration.ofMinutes(5), EARLIER_THAT_NIGHT)).isEqualTo(accepted);
    }

    @Test
    void settingsHaveUpperBoundsSoOneSearchCantScanEverything() {
        SearchSettings d = SearchSettings.defaults();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> d.withRadius(SearchSettings.MAX_RADIUS_METERS + 1))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> d.withWindow(Duration.ofMinutes(1), Duration.ofHours(3)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(d.withRadius(SearchSettings.MAX_RADIUS_METERS).pickupRadiusMeters()).isEqualTo(2_000);
    }

    @Test
    void neverOpensBeforeTheRiderCanGetThere() {
        // Searching at 02:58 for "leave at 03:00": the window would open at 02:50, but with a
        // 5-minute walk the rider can't be at the pickup before 03:03.
        Instant now = Instant.parse("2026-12-14T02:58:00Z");
        Duration walk = Duration.ofMinutes(5);

        assertThat(QUERY.acceptsPickupAt(Instant.parse("2026-12-14T02:55:00Z"), walk, now)).isFalse();
        assertThat(QUERY.acceptsPickupAt(Instant.parse("2026-12-14T03:02:59Z"), walk, now)).isFalse();
        assertThat(QUERY.acceptsPickupAt(Instant.parse("2026-12-14T03:03:00Z"), walk, now)).isTrue();
    }

    @Test
    void thePickupAreaIsTheRadiusAroundTheStart() {
        GeoPoint start = new GeoPoint(12.95, 77.62);
        RideQuery q = new RideQuery(start, new GeoPoint(12.95, 77.69), Instant.parse("2026-12-14T03:00:00Z"),
                SearchSettings.defaults().withRadius(750));

        assertThat(q.pickupArea()).isEqualTo(new Circle(start, 750));
    }

    @Test
    void theLongestWalkIsTheRadiusAtTheSlowestPace() {
        assertThat(QUERY.longestWalk()).isEqualTo(Duration.ofMillis(1_250_000)); // 1 km at 0.8 m/s
    }

    @Test
    void aWalkSlowerThanThatIsNeverAcceptedHoweverWellTheCarIsTimed() {
        Duration longest = QUERY.longestWalk();
        Instant atPickup = QUERY.leaveTime().plus(longest);

        assertThat(QUERY.acceptsPickupAt(atPickup, longest, EARLIER_THAT_NIGHT)).isTrue();
        assertThat(QUERY.acceptsPickupAt(atPickup.plusMillis(1), longest.plusMillis(1), EARLIER_THAT_NIGHT)).isFalse();
    }

    @Test
    void thePickupWindowRunsFromTheEarliestToTheLatestAcceptableEta() {
        PickupWindow w = QUERY.pickupWindow(EARLIER_THAT_NIGHT);

        assertThat(w.earliest()).isEqualTo(QUERY.leaveTime().minus(QUERY.settings().earlierBy()));
        assertThat(w.latest()).isEqualTo(QUERY.leaveTime().plus(QUERY.longestWalk()).plus(QUERY.settings().laterBy()));
    }

    @Test
    void thePickupWindowNeverOpensInThePastAndIsEmptyOnceItHasPassed() {
        Instant duringIt = QUERY.leaveTime();
        assertThat(QUERY.pickupWindow(duringIt).earliest()).isEqualTo(duringIt);
        assertThat(QUERY.pickupWindow(QUERY.leaveTime().plus(Duration.ofHours(3))).isEmpty()).isTrue();
    }
}
