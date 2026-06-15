package br.com.marketplace.orderservice.infrastructure.config;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Programmatic Resilience4j wiring that complements the YAML instance config.
 *
 * Responsibilities:
 *  1. Register global event listeners on every CB and Retry instance the moment
 *     they are created, so state transitions and retry attempts appear in the log.
 *  2. Micrometer metrics (CB state, call duration, retry count) are published
 *     automatically by the spring-boot-actuator + resilience4j-micrometer integration;
 *     no extra code is needed here for metrics.
 *
 * Instance parameters (sliding-window-size, failure-rate-threshold, etc.) stay in
 * application.yml so they can be overridden per environment without a rebuild.
 */
@Configuration
public class Resilience4jConfig {

    private static final Logger log = LoggerFactory.getLogger(Resilience4jConfig.class);

    /**
     * Hooks into the {@link CircuitBreakerRegistry} to attach event listeners to
     * every CB instance the moment it is first used (lazy creation).
     *
     * <ul>
     *   <li>State transitions (CLOSED → OPEN, OPEN → HALF_OPEN, etc.) are logged
     *       at WARN so they surface in production alerting pipelines.</li>
     *   <li>Rejected calls (circuit OPEN) are logged at DEBUG to avoid log spam
     *       during sustained outages.</li>
     * </ul>
     */
    @Bean
    public RegistryEventConsumer<CircuitBreaker> circuitBreakerEventConsumer() {
        return new RegistryEventConsumer<>() {

            @Override
            public void onEntryAddedEvent(EntryAddedEvent<CircuitBreaker> event) {
                CircuitBreaker cb = event.getAddedEntry();

                cb.getEventPublisher()
                        .onStateTransition(e -> log.warn(
                                "CircuitBreaker [{}]: {} → {}",
                                e.getCircuitBreakerName(),
                                e.getStateTransition().getFromState(),
                                e.getStateTransition().getToState()))
                        .onCallNotPermitted(e -> log.debug(
                                "CircuitBreaker [{}] rejected call — circuit is OPEN",
                                e.getCircuitBreakerName()))
                        .onError(e -> log.warn(
                                "CircuitBreaker [{}] recorded failure (duration {}ms): {}",
                                e.getCircuitBreakerName(),
                                e.getElapsedDuration().toMillis(),
                                e.getThrowable().getMessage()))
                        .onSlowCallRateExceeded(e -> log.warn(
                                "CircuitBreaker [{}] slow-call rate exceeded: {}%",
                                e.getCircuitBreakerName(),
                                e.getSlowCallRate()));
            }

            @Override
            public void onEntryRemovedEvent(
                    io.github.resilience4j.core.registry.EntryRemovedEvent<CircuitBreaker> event) {
                // nothing to clean up
            }

            @Override
            public void onEntryReplacedEvent(
                    io.github.resilience4j.core.registry.EntryReplacedEvent<CircuitBreaker> event) {
                // nothing to clean up
            }
        };
    }

    /**
     * Attaches a listener to every {@link Retry} instance so that each retry
     * attempt is logged at WARN with the attempt number and root cause.
     *
     * Exhausted retries are logged at ERROR so they can be differentiated from
     * transient retry noise in dashboards.
     */
    @Bean
    public RegistryEventConsumer<Retry> retryEventConsumer() {
        return new RegistryEventConsumer<>() {

            @Override
            public void onEntryAddedEvent(EntryAddedEvent<Retry> event) {
                event.getAddedEntry()
                        .getEventPublisher()
                        .onRetry(e -> log.warn(
                                "Retry [{}] attempt #{}: {}",
                                e.getName(),
                                e.getNumberOfRetryAttempts(),
                                e.getLastThrowable() != null
                                        ? e.getLastThrowable().getMessage()
                                        : "no exception"))
                        .onError(e -> log.error(
                                "Retry [{}] exhausted after {} attempt(s): {}",
                                e.getName(),
                                e.getNumberOfRetryAttempts(),
                                e.getLastThrowable().getMessage()));
            }

            @Override
            public void onEntryRemovedEvent(
                    io.github.resilience4j.core.registry.EntryRemovedEvent<Retry> event) {}

            @Override
            public void onEntryReplacedEvent(
                    io.github.resilience4j.core.registry.EntryReplacedEvent<Retry> event) {}
        };
    }
}
