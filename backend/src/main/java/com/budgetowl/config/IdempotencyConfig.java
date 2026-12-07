package com.budgetowl.config;

import com.budgetowl.idempotency.service.IdempotencyPurge;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Wiring for the hourly purge of stored idempotency responses (ADR-0063), after {@link
 * NetWorthHistoryConfig}'s pattern: registered only when {@code scheduler-enabled} is true — the
 * default — and on a thread of its own, so it can never hold up another job. The test suite turns
 * it off and calls {@link IdempotencyPurge#purgeExpired()} itself.
 */
@Configuration
public class IdempotencyConfig {

    private static final Duration FIRST_RUN = Duration.ofMinutes(2);
    private static final Duration EVERY = Duration.ofHours(1);

    @Configuration
    @ConditionalOnBooleanProperty(
            name = "budgetowl.idempotency.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler {

        @Bean
        IdempotencyPurgeSchedule idempotencyPurgeSchedule(IdempotencyPurge purge) {
            return new IdempotencyPurgeSchedule(purge);
        }
    }

    static final class IdempotencyPurgeSchedule
            implements SmartInitializingSingleton, DisposableBean {

        private final IdempotencyPurge purge;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        IdempotencyPurgeSchedule(IdempotencyPurge purge) {
            this.purge = purge;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("idempotency-purge-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    this::runQuietly, Instant.now().plus(FIRST_RUN), EVERY);
        }

        /** A failed run is retried at the next turn; it must not cancel the schedule. */
        private void runQuietly() {
            try {
                purge.purgeExpired();
            } catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(IdempotencyConfig.class)
                        .warn("Idempotency purge failed: {}", failure.getClass().getName());
            }
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
