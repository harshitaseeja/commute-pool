package io.github.harshitaseeja.commutepool.simulator.scenario;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything that decides a simulated day, read from a scenario YAML file (framing §10). The same
 * scenario and seed always produce the same trips and searches.
 *
 * @param drivers         driver commuters; each drives to work in the morning
 * @param eveningShare    share of drivers who also drive home in the evening (0..1)
 * @param riders          rider searches to sample for load tests
 * @param seatWeights     seats offered → relative weight, e.g. {1: 10, 3: 40}
 */
@ConfigurationProperties("scenario")
public record Scenario(String name, long seed, int drivers, double eveningShare, int riders,
                       Map<Integer, Double> seatWeights, TimeBand morning, TimeBand evening,
                       List<Place> homes, List<Place> hubs) {

    /** The API accepts 1 to 6 seats per trip. */
    static final int MAX_SEATS = 6;

    public Scenario {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(morning, "morning");
        Objects.requireNonNull(evening, "evening");
        seatWeights = Map.copyOf(seatWeights);
        homes = List.copyOf(homes);
        hubs = List.copyOf(hubs);
        if (drivers < 0 || riders < 0 || !(eveningShare >= 0 && eveningShare <= 1)) {
            throw new IllegalArgumentException("counts must be >= 0 and the evening share in 0..1");
        }
        if (homes.isEmpty() || hubs.isEmpty() || seatWeights.isEmpty()) {
            throw new IllegalArgumentException("a scenario needs homes, hubs and seat weights");
        }
        if (seatWeights.keySet().stream().anyMatch(seats -> seats < 1 || seats > MAX_SEATS)
                || seatWeights.values().stream().anyMatch(w -> !(w > 0))) {
            throw new IllegalArgumentException("seat counts must be 1.." + MAX_SEATS + " with positive weights");
        }
    }
}
