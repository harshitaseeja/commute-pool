package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.app.adapter.out.live.InMemoryLivePositions;
import io.github.harshitaseeja.commutepool.app.adapter.out.live.InProcessLiveFeed;
import io.github.harshitaseeja.commutepool.app.adapter.out.notify.LoggingNotifications;
import io.github.harshitaseeja.commutepool.app.adapter.out.persistence.JdbcLateStarts;
import io.github.harshitaseeja.commutepool.app.adapter.out.persistence.JdbcPrivacyZones;
import io.github.harshitaseeja.commutepool.application.LateStarts;
import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.LivePositions;
import io.github.harshitaseeja.commutepool.application.LiveTripRegistry;
import io.github.harshitaseeja.commutepool.application.Notifications;
import io.github.harshitaseeja.commutepool.application.PrivacyZones;
import io.github.harshitaseeja.commutepool.application.RemindLateDrivers;
import io.github.harshitaseeja.commutepool.application.ReportPosition;
import io.github.harshitaseeja.commutepool.application.RiderBoarding;
import io.github.harshitaseeja.commutepool.application.StartTrip;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.application.WatchTrip;
import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;

/**
 * Wires live trips (ADR-0010). The live-state adapters are this server's memory with
 * {@code commute-pool.live.transport=memory} (the default), or shared through Redis with
 * {@code redis} ({@link RedisLiveConfig}).
 */
@Configuration(proxyBeanMethods = false)
public class LiveConfig {

    @Bean
    PrivacyZones privacyZones(JdbcClient jdbc) {
        return new JdbcPrivacyZones(jdbc);
    }

    @Bean
    LateStarts lateStarts(JdbcClient jdbc) {
        return new JdbcLateStarts(jdbc);
    }

    @Bean
    Notifications notifications() {
        return new LoggingNotifications();
    }

    @Bean
    @ConditionalOnProperty(name = "commute-pool.live.transport", havingValue = "memory")
    InMemoryLivePositions livePositions(@Value("${commute-pool.live.position-ttl}") Duration ttl, Clock clock) {
        return new InMemoryLivePositions(ttl, clock);
    }

    @Bean
    @ConditionalOnProperty(name = "commute-pool.live.transport", havingValue = "memory")
    LiveFeed liveFeed() {
        return new InProcessLiveFeed();
    }

    @Bean
    LiveTripRegistry liveTripRegistry(Trips trips, PrivacyZones zones, TrafficModel traffic, Clock clock,
                                      @Value("${commute-pool.live.registry-capacity}") int capacity) {
        return new LiveTripRegistry(trips, zones, traffic, clock, capacity);
    }

    @Bean
    StartTrip startTrip(Trips trips, Transactions transactions, PrivacyZones zones, LiveTripRegistry registry,
                        LiveFeed feed, SecureRandom random, Clock clock) {
        return new StartTrip(trips, transactions, zones, registry, feed, random, clock);
    }

    @Bean
    ReportPosition reportPosition(LiveTripRegistry registry, LivePositions positions, LiveFeed feed, ServiceArea area,
                                  Clock clock) {
        return new ReportPosition(registry, positions, feed, area, clock);
    }

    @Bean
    RiderBoarding riderBoarding(Trips trips, Transactions transactions, LivePositions positions, LiveFeed feed,
                                TrafficModel traffic, Clock clock) {
        return new RiderBoarding(trips, transactions, positions, feed, traffic, clock);
    }

    @Bean
    WatchTrip watchTrip(Trips trips, LiveTripRegistry registry, LivePositions positions, Clock clock) {
        return new WatchTrip(trips, registry, positions, clock);
    }

    @Bean
    RemindLateDrivers remindLateDrivers(LateStarts lateStarts, Notifications notifications, Clock clock) {
        return new RemindLateDrivers(lateStarts, notifications, clock);
    }
}
