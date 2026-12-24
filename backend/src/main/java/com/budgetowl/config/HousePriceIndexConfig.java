package com.budgetowl.config;

import com.budgetowl.asset.service.HomeIndexService;
import com.budgetowl.instance.service.FhfaIndexSource;
import com.budgetowl.instance.service.HousePriceIndexSource;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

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
    @EnableScheduling
    @ConditionalOnBooleanProperty(
            name = "budgetowl.house-price-index.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler implements SchedulingConfigurer {

        /** Three minutes after start-up, so a restart loop does not become a download loop. */
        private static final Duration FIRST_CHECK = Duration.ofMinutes(3);

        private final HomeIndexService homeIndex;
        private final HousePriceIndexProperties properties;

        Scheduler(HomeIndexService homeIndex, HousePriceIndexProperties properties) {
            this.homeIndex = homeIndex;
            this.properties = properties;
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addFixedDelayTask(
                    new FixedDelayTask(
                            homeIndex::refresh, properties.checkInterval(), FIRST_CHECK));
        }
    }
}
