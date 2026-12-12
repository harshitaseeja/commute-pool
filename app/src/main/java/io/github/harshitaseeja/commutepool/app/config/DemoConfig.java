package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.LivePositions;
import io.github.harshitaseeja.commutepool.application.LiveTripRegistry;
import io.github.harshitaseeja.commutepool.application.PurgeOldTrips;
import io.github.harshitaseeja.commutepool.application.ReplayTrip;
import io.github.harshitaseeja.commutepool.application.RiderBoarding;
import io.github.harshitaseeja.commutepool.application.StartTrip;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.Trips;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executors;

/**
 * The public demo's extras (framing §10), each off unless switched on (the {@code demo} profile
 * switches them all on): deleting old trips, and replaying a booked trip sped up.
 */
@Configuration(proxyBeanMethods = false)
public class DemoConfig {

    @Bean
    @ConditionalOnProperty(name = "commute-pool.retention.enabled", havingValue = "true")
    PurgeOldTrips purgeOldTrips(Trips trips, Clock clock, @Value("${commute-pool.retention.keep}") Duration keep) {
        return new PurgeOldTrips(trips, keep, clock);
    }

    /** Closed at shutdown (Spring calls {@code close()}): running replays stop and delete their copies. */
    @Bean
    @ConditionalOnProperty(name = "commute-pool.demo.replays.enabled", havingValue = "true")
    ReplayTrip replayTrip(Trips trips, Transactions transactions, StartTrip startTrip, RiderBoarding boarding,
                          LiveTripRegistry registry, LivePositions positions, LiveFeed feed, SecureRandom random,
                          Clock clock, @Value("${commute-pool.demo.replays.speed}") int speed,
                          @Value("${commute-pool.demo.replays.max-concurrent}") int maxConcurrent) {
        return new ReplayTrip(trips, transactions, startTrip, boarding, registry, positions, feed, random,
                Executors.newVirtualThreadPerTaskExecutor(), duration -> Thread.sleep(duration), clock,
                new ReplayTrip.Settings(speed, maxConcurrent));
    }
}
