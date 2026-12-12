package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.matching.BandedTrafficModel;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/**
 * The traffic factor ETAs multiply free-flow times by (framing §8.2, ADR-0013): time-of-day bands
 * in Bengaluru's local time, from TomTom's 2025 hourly congestion and a correction for
 * GraphHopper's optimistic free flow (case study bengaluru-traffic-and-roads). The numbers live in
 * {@code application.yaml}, so a manual check can change them without a build.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TrafficConfig.TrafficProperties.class)
public class TrafficConfig {

    /**
     * @param model         {@code bands} (the measured model) or {@code empty-roads} (factor 1, for tests)
     * @param zone          the local time the bands are in
     * @param defaultFactor for departures no band covers
     */
    @ConfigurationProperties("commute-pool.traffic")
    record TrafficProperties(String model, ZoneId zone, double defaultFactor, List<BandProperties> bands) {
    }

    /** One band, {@code from} inclusive to {@code to} exclusive; may cross midnight. */
    record BandProperties(LocalTime from, LocalTime to, double factor) {
    }

    @Bean
    TrafficModel trafficModel(TrafficProperties p) {
        return switch (p.model()) {
            case "empty-roads" -> TrafficModel.EMPTY_ROADS;
            case "bands" -> new BandedTrafficModel(p.zone(),
                    p.bands().stream().map(b -> new BandedTrafficModel.Band(b.from(), b.to(), b.factor())).toList(),
                    p.defaultFactor());
            default -> throw new IllegalArgumentException("commute-pool.traffic.model must be bands or empty-roads: " + p.model());
        };
    }
}
