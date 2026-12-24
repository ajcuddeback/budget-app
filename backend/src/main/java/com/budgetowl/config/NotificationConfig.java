package com.budgetowl.config;

import com.budgetowl.notify.service.NotificationHttpClient;
import com.budgetowl.notify.service.NotificationJob;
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
 * Wiring for notifications (ADR-0074): the outbound client, and the sender's schedule. Creating
 * these makes no request: nothing does until the administrator switches notifications on and a
 * member saves a destination.
 */
@Configuration
@EnableConfigurationProperties(NotificationProperties.class)
public class NotificationConfig {

    @Bean
    NotificationHttpClient notificationHttpClient(NotificationProperties properties) {
        return NotificationHttpClient.direct(properties.deadline());
    }

    /**
     * The schedule, after {@link BankScheduleConfig}'s pattern: a thread of its own, so a slow
     * destination never holds up anything else. Off in the test suite.
     */
    @Configuration
    @ConditionalOnBooleanProperty(
            name = "budgetowl.notifications.scheduler-enabled",
            matchIfMissing = true)
    static class Schedule {

        /** Three minutes after start-up, so a restart loop does not become a send loop. */
        private static final Duration FIRST_RUN = Duration.ofMinutes(3);

        @Bean
        NotificationSchedule notificationSchedule(
                NotificationJob job, NotificationProperties properties) {
            return new NotificationSchedule(job, properties.checkInterval());
        }
    }

    static final class NotificationSchedule implements SmartInitializingSingleton, DisposableBean {

        private final NotificationJob job;
        private final Duration every;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        NotificationSchedule(NotificationJob job, Duration every) {
            this.job = job;
            this.every = every;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("notifications-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    job::runDueWork, Instant.now().plus(Schedule.FIRST_RUN), every);
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
