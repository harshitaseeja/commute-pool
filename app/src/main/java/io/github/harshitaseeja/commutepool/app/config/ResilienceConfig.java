package io.github.harshitaseeja.commutepool.app.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/**
 * Turns on Spring Framework 7's {@code @ConcurrencyLimit} (and {@code @Retryable}), used to shed
 * search load when the server is full (ADR-0007).
 */
@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
public class ResilienceConfig {
}
