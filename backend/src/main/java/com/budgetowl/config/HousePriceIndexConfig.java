package com.budgetowl.config;

import com.budgetowl.asset.service.HomeIndexService;
import com.budgetowl.instance.service.FhfaIndexSource;
import com.budgetowl.instance.service.HousePriceIndexSource;
import java.net.ProxySelector;
import java.net.http.HttpClient;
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
 * Wiring for the house price index (ADR-0072): the HTTP client, and the background check that uses
 * it. The client follows <b>no redirects</b>, uses the JVM's default certificate validation over
 * HTTPS (the only scheme {@link HousePriceIndexProperties} accepts) and honours the JVM's proxy
 * settings, as {@link MetalPriceConfig}'s does.
 */
@Configuration
@EnableConfigurationProperties(HousePriceIndexProperties.class)
public class HousePriceIndexConfig {

    @Bean
    HousePriceIndexSource housePriceIndexSource(HousePriceIndexProperties properties) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(properties.connectTimeout())
                        .proxy(ProxySelector.getDefault())
                        .build();
        return new FhfaIndexSource(
                http,
                properties.url(),
                properties.requestTimeout(),
                properties.maximumSize().toBytes());
    }

    /**
     * The background check, registered only when {@code scheduler-enabled} is true, the default.
     * The test suite turns it off, so no test can make a request whatever it switches on.
     */
    @Configuration
    @ConditionalOnBooleanProperty(
            name = "budgetowl.house-price-index.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler {

        /**
         * Not a {@code TaskScheduler} bean: Spring's scheduling registrar would find it and run the
         * other checks on it too, which is the sharing this avoids.
         */
        @Bean
        HousePriceIndexSchedule housePriceIndexSchedule(
                HomeIndexService homeIndex, HousePriceIndexProperties properties) {
            return new HousePriceIndexSchedule(homeIndex, properties.checkInterval());
        }
    }

    /**
     * Runs the refresh on a thread of its own, as {@link NetWorthHistoryConfig} does: a download
     * can take its full two minutes, and on the shared scheduler it would hold up the metal price
     * check and every other job behind it.
     */
    static final class HousePriceIndexSchedule
            implements SmartInitializingSingleton, DisposableBean {

        /** Three minutes after start-up, so a restart loop does not become a download loop. */
        private static final Duration FIRST_CHECK = Duration.ofMinutes(3);

        private final HomeIndexService homeIndex;
        private final Duration interval;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        HousePriceIndexSchedule(HomeIndexService homeIndex, Duration interval) {
            this.homeIndex = homeIndex;
            this.interval = interval;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("house-price-index-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    homeIndex::refresh, Instant.now().plus(FIRST_CHECK), interval);
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
