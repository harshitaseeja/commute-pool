package io.github.harshitaseeja.commutepool.matching;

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
}
