package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.app.adapter.out.persistence.JdbcTrips;
import io.github.harshitaseeja.commutepool.app.adapter.out.persistence.RouteCache;
import io.github.harshitaseeja.commutepool.app.adapter.out.persistence.SpringTransactions;
import io.github.harshitaseeja.commutepool.application.BookSeat;
import io.github.harshitaseeja.commutepool.application.PublishTrip;
import io.github.harshitaseeja.commutepool.application.SearchRides;
import io.github.harshitaseeja.commutepool.application.Transactions;
import io.github.harshitaseeja.commutepool.application.Trips;
import io.github.harshitaseeja.commutepool.geo.ServiceArea;
import io.github.harshitaseeja.commutepool.matching.StraightLineWalking;
import io.github.harshitaseeja.commutepool.matching.TrafficModel;
import io.github.harshitaseeja.commutepool.matching.TripMatcher;
import io.github.harshitaseeja.commutepool.trip.StopPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;

/**
 * Wires the plain-Java use cases to their adapters. The only place that knows both sides
 * (ADR-0004): swapping an adapter (say, a real foot-routing service) is a change here.
 */
@Configuration(proxyBeanMethods = false)
public class UseCaseConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Published routes never change, so search keeps the ones it loads (ADR-0009), in a share of
     * whatever heap this JVM has: ~63k routes in 4 GB, ~7.5k in the 512 MB fallback host.
     */
    @Bean
    RouteCache routeCache(@Value("${commute-pool.route-cache.heap-fraction}") double heapFraction) {
        return RouteCache.sizedFor(Runtime.getRuntime().maxMemory(), heapFraction);
    }

    @Bean
    Trips trips(JdbcClient jdbc, RouteCache routeCache) {
        return new JdbcTrips(jdbc, routeCache);
    }

    @Bean
    Transactions transactions(TransactionTemplate template) {
        return new SpringTransactions(template);
    }

    /** Empty roads until the traffic factor is measured (framing §8.2, open problem 3). */
    @Bean
    TrafficModel trafficModel() {
        return TrafficModel.EMPTY_ROADS;
    }

    /** v1 matching: straight-line walking with a detour factor until foot routing exists. */
    @Bean
    TripMatcher tripMatcher(@Value("${commute-pool.walking-detour-factor}") double detourFactor, TrafficModel traffic) {
        return TripMatcher.v1(StraightLineWalking.withDetour(detourFactor), traffic);
    }

    /** One city for now: the road data and the search index's projection cover only Bengaluru (ADR-0007). */
    @Bean
    ServiceArea serviceArea() {
        return ServiceArea.BENGALURU;
    }

    @Bean
    PublishTrip publishTrip(Trips trips, Transactions transactions, ServiceArea area, Clock clock) {
        return new PublishTrip(trips, transactions, StopPolicy.ANYWHERE, area, clock);
    }

    @Bean
    SearchRides searchRides(Trips trips, TripMatcher matcher, ServiceArea area,
                            @Value("${commute-pool.search.budget}") Duration budget, Clock clock) {
        return new SearchRides(trips, matcher, area, budget, clock);
    }

    /** Trip PINs and privacy zones must not be guessable. */
    @Bean
    SecureRandom secureRandom() {
        return new SecureRandom();
    }

    @Bean
    BookSeat bookSeat(Trips trips, Transactions transactions, TrafficModel traffic, SecureRandom random, Clock clock) {
        return new BookSeat(trips, transactions, traffic, random, clock);
    }
}
