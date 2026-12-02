package com.budgetowl.config;

import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Wiring for the net worth history rebuild (ADR-0055), after {@link MetalPriceConfig}'s pattern.
 *
 * <p>The task is registered only when {@code scheduler-enabled} is true — the default. The test
 * suite turns it off, so no test is rebuilt behind its own back.
 *
 * <p><b>Its own thread.</b> A rebuild can take a while for a household with years of data, and on
 * the shared scheduler it would hold up the metal price check behind it. Not Spring's shared
 * scheduling registrar for that reason.
 */
@Configuration
@EnableConfigurationProperties(NetWorthHistoryProperties.class)
public class NetWorthHistoryConfig {

    /** A minute after start-up, so a restart loop does not become a rebuild loop. */
    private static final Duration FIRST_RUN = Duration.ofMinutes(1);

    @Configuration
    @ConditionalOnBooleanProperty(
            name = "budgetowl.net-worth-history.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler {

        /**
         * Not a {@code TaskScheduler} bean: Spring's scheduling registrar would find it and run the
         * metal price check on it too, which is the sharing this avoids.
         */
        @Bean
        NetWorthHistorySchedule netWorthHistorySchedule(
                NetWorthHistoryJob job, NetWorthHistoryProperties properties) {
            return new NetWorthHistorySchedule(job, properties.checkInterval());
        }
    }

    /** Runs the job on a thread of its own, from a minute after start-up. */
    static final class NetWorthHistorySchedule
            implements SmartInitializingSingleton, DisposableBean {

        private final NetWorthHistoryJob job;
        private final Duration interval;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        NetWorthHistorySchedule(NetWorthHistoryJob job, Duration interval) {
            this.job = job;
            this.interval = interval;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("net-worth-history-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    job::runDueWork, Instant.now().plus(FIRST_RUN), interval);
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
