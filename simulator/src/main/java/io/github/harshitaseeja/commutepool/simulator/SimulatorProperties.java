package io.github.harshitaseeja.commutepool.simulator;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param graphhopperUrl  the local GraphHopper server (routing/run-graphhopper.sh)
 * @param apiUrl          the commute-pool API
 * @param parallelism     HTTP calls in flight at once
 */
@ConfigurationProperties("simulator")
public record SimulatorProperties(String graphhopperUrl, String apiUrl, int parallelism) {
}
