package io.github.harshitaseeja.commutepool.app.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on {@code @Scheduled} jobs; tests switch it off to control time themselves. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "commute-pool.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
