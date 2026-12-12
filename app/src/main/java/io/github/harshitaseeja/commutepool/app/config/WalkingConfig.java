package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.app.adapter.out.walking.GraphHopperWalking;
import io.github.harshitaseeja.commutepool.matching.StraightLineWalking;
import io.github.harshitaseeja.commutepool.matching.WalkingDistance;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Chooses how walks are measured (ADR-0012): on the real footpath network through a local
 * GraphHopper ({@code commute-pool.walking.mode=graphhopper}), or straight line × detour factor
 * ({@code straight-line}, the default), for hosts with no routing server (framing §11). The
 * GraphHopper adapter falls back to the straight line whenever GraphHopper can't answer.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WalkingConfig.WalkingProperties.class)
public class WalkingConfig {

    /** {@code commute-pool.walking.*}, checked at startup so a typo fails fast. */
    @ConfigurationProperties("commute-pool.walking")
    record WalkingProperties(String mode, double detourFactor, String graphhopperUrl, Duration timeout, int cachedTrees) {
        WalkingProperties {
            Objects.requireNonNull(mode, "commute-pool.walking.mode");
            if (!(detourFactor >= 1) || cachedTrees < 1 || timeout == null || timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("commute-pool.walking: detour-factor >= 1, cached-trees >= 1,"
                        + " timeout > 0 required");
            }
        }
    }

    @Bean
    WalkingDistance walking(WalkingProperties p, Clock clock) {
        StraightLineWalking straightLine = StraightLineWalking.withDetour(p.detourFactor());
        return switch (p.mode()) {
            case "straight-line" -> straightLine;
            case "graphhopper" -> new GraphHopperWalking(
                    // plain HTTP/1.1: HTTP/2's upgrade dance buys nothing against a local server
                    HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(p.timeout()).build(),
                    p.graphhopperUrl(), p.timeout(), StraightLineWalking.DEFAULT_SPEED, straightLine, p.cachedTrees(), clock);
            default -> throw new IllegalArgumentException("commute-pool.walking.mode must be straight-line or graphhopper: "
                    + p.mode());
        };
    }
}
