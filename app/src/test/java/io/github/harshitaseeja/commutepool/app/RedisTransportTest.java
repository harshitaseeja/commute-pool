package io.github.harshitaseeja.commutepool.app;

import io.github.harshitaseeja.commutepool.app.adapter.out.live.RedisLiveFeed;
import io.github.harshitaseeja.commutepool.app.adapter.out.live.RedisLivePositions;
import io.github.harshitaseeja.commutepool.application.LiveFeed;
import io.github.harshitaseeja.commutepool.application.LivePositions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.GenericContainer;

import static org.assertj.core.api.Assertions.assertThat;

/** The whole app wired for several servers: live state goes through Redis, not memory. */
@SpringBootTest(properties = {"commute-pool.live.transport=redis", "commute-pool.scheduling.enabled=false"})
@Import({PostgresContainer.class, RedisTransportTest.Redis.class})
class RedisTransportTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Redis {
        @Bean
        @ServiceConnection(name = "redis")
        GenericContainer<?> redis() {
            return new GenericContainer<>("redis:8.4-alpine").withExposedPorts(6379);
        }
    }

    @Autowired
    LivePositions positions;

    @Autowired
    LiveFeed feed;

    @Test
    void liveStateIsShared() {
        assertThat(positions).isInstanceOf(RedisLivePositions.class);
        assertThat(feed).isInstanceOf(RedisLiveFeed.class);
    }
}
