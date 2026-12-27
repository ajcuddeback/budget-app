package com.budgetowl.config;

import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.service.LogPurge;
import com.budgetowl.logs.service.LogSettingsService;
import com.budgetowl.logs.service.capture.LogCaptureInstaller;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Wiring for Admin → Logs (docs/features/logs.md, ADR-0090): the capture, the stored levels applied
 * at start-up, and the two schedules, after {@link IdempotencyConfig}'s pattern — a thread of their
 * own, so neither can hold up another job.
 */
@Configuration
@EnableConfigurationProperties(LogsProperties.class)
public class LogsConfig {

    /** How often each instance re-reads the stored levels and ends the expired ones. */
    static final Duration LEVEL_CHECK = Duration.ofMinutes(1);

    @Bean
    @ConditionalOnBooleanProperty(name = "budgetowl.logs.capture-enabled", matchIfMissing = true)
    LogCaptureInstaller logCaptureInstaller(AppLogRepository logs) {
        return new LogCaptureInstaller(logs);
    }

    /**
     * Applies the stored levels once the context is up, whatever the scheduler: a level set before
     * a restart survives it, and one that expired while the server was off is removed first.
     */
    @Bean
    StoredLevelsAtStartup storedLevelsAtStartup(LogSettingsService settings) {
        return new StoredLevelsAtStartup(settings);
    }

    record StoredLevelsAtStartup(LogSettingsService settings)
            implements SmartInitializingSingleton {

        @Override
        public void afterSingletonsInstantiated() {
            try {
                settings.reconcile();
            } catch (RuntimeException failure) {
                // A database that is not ready yet must not stop the server; the next check
                // applies.
                LoggerFactory.getLogger(LogsConfig.class)
                        .warn(
                                "stored log levels not applied type={}",
                                failure.getClass().getName());
            }
        }
    }

    @Configuration
    @ConditionalOnBooleanProperty(name = "budgetowl.logs.scheduler-enabled", matchIfMissing = true)
    static class Scheduler {

        @Bean
        LogSchedule logSchedule(LogPurge purge, LogSettingsService settings) {
            return new LogSchedule(purge, settings);
        }
    }

    static final class LogSchedule implements SmartInitializingSingleton, DisposableBean {

        private static final Duration FIRST_PURGE = Duration.ofMinutes(2);

        private final LogPurge purge;
        private final LogSettingsService settings;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        LogSchedule(LogPurge purge, LogSettingsService settings) {
            this.purge = purge;
            this.settings = settings;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("log-maintenance-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    () -> quietly(settings::reconcile, "log level check"),
                    Instant.now().plus(LEVEL_CHECK),
                    LEVEL_CHECK);
            scheduler.scheduleWithFixedDelay(
                    () -> quietly(purge::purge, "log purge"),
                    Instant.now().plus(FIRST_PURGE),
                    LogPurge.EVERY);
        }

        /** A failed run is retried at the next turn; it must not cancel the schedule. */
        private static void quietly(Runnable work, String what) {
            try {
                work.run();
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(LogsConfig.class)
                        .warn("{} failed type={}", what, failure.getClass().getName());
            }
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
