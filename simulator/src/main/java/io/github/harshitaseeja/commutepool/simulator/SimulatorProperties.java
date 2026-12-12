package io.github.harshitaseeja.commutepool.simulator;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param graphhopperUrl  the local GraphHopper server (routing/run-graphhopper.sh)
 * @param apiUrl          the commute-pool API
 * @param parallelism     HTTP calls in flight at once
 * @param adminToken      sent as X-Demo-Admin-Token on driver-side writes, when the API is the
 *                        public demo (which is rider-only); empty otherwise
 */
@ConfigurationProperties("simulator")
public record SimulatorProperties(String graphhopperUrl, String apiUrl, int parallelism, String adminToken) {

    public SimulatorProperties {
        adminToken = adminToken == null ? "" : adminToken;
    }
}
