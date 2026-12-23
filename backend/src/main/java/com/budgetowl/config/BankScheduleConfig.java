package com.budgetowl.config;

import com.budgetowl.bank.service.BankSyncJob;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * The bank sync schedule, after {@link NetWorthHistoryConfig}'s pattern: a thread of its own, so
 * one instance syncs one connection at a time and never holds up anything else. Not started without
 * a connections key, and off in the test suite. The interval here is only how often it looks; each
 * connection is due every six hours ({@link BankSyncJob}).
 */
@Configuration
@ConditionalOnBooleanProperty(
        name = "budgetowl.connections.scheduler-enabled",
        matchIfMissing = true)
public class BankScheduleConfig {

    private static final Duration FIRST_RUN = Duration.ofMinutes(1);
    private static final Duration LOOK_EVERY = Duration.ofMinutes(10);

    @Bean
    BankSchedule bankSchedule(BankSyncJob job) {
        return new BankSchedule(job);
    }

    static final class BankSchedule implements SmartInitializingSingleton, DisposableBean {

        private final BankSyncJob job;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        BankSchedule(BankSyncJob job) {
            this.job = job;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("bank-sync-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            if (!job.enabled()) {
                return;
            }
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    job::runDueWork, Instant.now().plus(FIRST_RUN), LOOK_EVERY);
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
