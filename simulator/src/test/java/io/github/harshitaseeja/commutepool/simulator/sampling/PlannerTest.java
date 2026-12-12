package io.github.harshitaseeja.commutepool.simulator.sampling;

import io.github.harshitaseeja.commutepool.simulator.scenario.Place;
import io.github.harshitaseeja.commutepool.simulator.scenario.Scenario;
import io.github.harshitaseeja.commutepool.simulator.scenario.TimeBand;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PlannerTest {

    private static final Place HSR = new Place("HSR", 12.9121, 77.6446, 1_500, 3);
    private static final Place BTM = new Place("BTM", 12.9166, 77.6101, 1_000, 1);
    private static final Place MANYATA = new Place("Manyata", 13.0450, 77.6200, 700, 1);
    private static final TimeBand MORNING = new TimeBand(LocalTime.of(8, 45), 40, LocalTime.of(7, 0), LocalTime.of(10, 45));
    private static final TimeBand EVENING = new TimeBand(LocalTime.of(18, 30), 45, LocalTime.of(16, 30), LocalTime.of(21, 30));

    private static Scenario scenario(long seed, int drivers, int riders) {
        return new Scenario("test", seed, drivers, 0.8, riders, Map.of(1, 1.0, 3, 3.0), MORNING, EVENING,
                List.of(HSR, BTM), List.of(MANYATA));
    }

    @Test
    void sameSeedSameTrips() {
        assertThat(Planner.trips(scenario(7, 200, 0))).isEqualTo(Planner.trips(scenario(7, 200, 0)));
        assertThat(Planner.trips(scenario(7, 200, 0))).isNotEqualTo(Planner.trips(scenario(8, 200, 0)));
    }

    @Test
    void changingTheRiderCountDoesNotChangeTheTrips() {
        assertThat(Planner.trips(scenario(7, 200, 10))).isEqualTo(Planner.trips(scenario(7, 200, 5_000)));
    }

    @Test
    void tripsStartAndEndInsideTheirPlacesAndTimeBands() {
        List<PlannedTrip> trips = Planner.trips(scenario(7, 2_000, 0));

        for (PlannedTrip t : trips) {
            Place home = t.home().equals("HSR") ? HSR : BTM;
            Point homeEnd = t.direction() == Direction.MORNING ? t.from() : t.to();
            assertThat(meters(homeEnd, home)).isLessThanOrEqualTo(home.radiusMeters() + 1);
            TimeBand band = t.direction() == Direction.MORNING ? MORNING : EVENING;
            assertThat(t.departure()).isBetween(band.earliest(), band.latest());
            assertThat(t.seats()).isIn(1, 3);
        }
    }

    @Test
    void weightsAndEveningShareShowInTheMix() {
        List<PlannedTrip> trips = Planner.trips(scenario(7, 4_000, 0));
        List<PlannedTrip> morning = trips.stream().filter(t -> t.direction() == Direction.MORNING).toList();

        assertThat(morning).hasSize(4_000);
        assertThat(trips.size() - morning.size()).isBetween(3_000, 3_400); // ~80% drive home too
        assertThat(morning.stream().filter(t -> t.home().equals("HSR")).count()).isBetween(2_800L, 3_200L); // weight 3:1
        assertThat(morning.stream().filter(t -> t.seats() == 3).count()).isBetween(2_800L, 3_200L);
    }

    @Test
    void idsAreUniqueAndStable() {
        List<PlannedTrip> trips = Planner.trips(scenario(7, 1_000, 0));
        Set<?> ids = trips.stream().map(PlannedTrip::id).collect(Collectors.toSet());
        assertThat(ids).hasSize(trips.size());
        assertThat(Planner.trips(scenario(7, 1_000, 0)).getFirst().id()).isEqualTo(trips.getFirst().id());
    }

    @Test
    void riderSearchesAreSeededToo() {
        assertThat(Planner.riderSearches(scenario(7, 0, 300))).isEqualTo(Planner.riderSearches(scenario(7, 0, 300)))
                .hasSize(300)
                .allSatisfy(s -> assertThat(s.leave()).isBetween(MORNING.earliest(), MORNING.latest()));
    }

    /** Equirectangular metres, plenty for a few kilometres. */
    private static double meters(Point p, Place place) {
        double dy = (p.lat() - place.lat()) * 111_195;
        double dx = (p.lon() - place.lon()) * 111_195 * Math.cos(Math.toRadians(place.lat()));
        return Math.hypot(dx, dy);
    }
}
