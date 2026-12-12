package io.github.harshitaseeja.commutepool.app.config;

import io.github.harshitaseeja.commutepool.app.adapter.out.live.RedisLiveFeed;
import io.github.harshitaseeja.commutepool.app.adapter.out.live.RedisLivePositions;
import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.LivePositions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.time.Duration;

/**
 * Live positions and fan-out shared through Redis, for more than one server (ADR-0010). The
 * listener container is Spring Boot's own (one pub/sub connection per server).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "commute-pool.live.transport", havingValue = "redis")
public class RedisLiveConfig {

    @Bean
    LivePositions livePositions(StringRedisTemplate redis, @Value("${commute-pool.live.position-ttl}") Duration ttl) {
        return new RedisLivePositions(redis, ttl);
    }

    @Bean
    LiveFeed liveFeed(StringRedisTemplate redis, RedisMessageListenerContainer container) {
        return new RedisLiveFeed(redis, container);
    }
}
