package com.budgetowl.config;

import com.budgetowl.instance.service.GoldApiPriceSource;
import com.budgetowl.instance.service.MetalPriceCompression;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceSource;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Clock;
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
 * Wiring for live metal prices (ADR-0050): the one HTTP client the core holds, and the background
 * check that uses it.
 *
 * <p>The client follows <b>no redirects</b> — a provider answering {@code 302} to an internal
 * address gets nothing — and uses the JVM's default certificate validation over HTTPS, which is the
 * only scheme {@link MetalPriceProperties} accepts. It honours the JVM's proxy settings, so an
 * operator behind an egress proxy can allow exactly one host.
 */
@Configuration
@EnableConfigurationProperties(MetalPriceProperties.class)
public class MetalPriceConfig {

    @Bean
    MetalPriceSource metalPriceSource(MetalPriceProperties properties, Clock clock) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(properties.connectTimeout())
                        .proxy(ProxySelector.getDefault())
                        .build();
        return new GoldApiPriceSource(
                http, properties.baseUrl(), properties.requestTimeout(), clock);
    }

    /**
     * The background check, registered only when {@code scheduler-enabled} is true — the default.
     * The test suite turns it off, so no test can make a request whatever it switches on.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnBooleanProperty(
            name = "budgetowl.metal-prices.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler implements SchedulingConfigurer {

        /** A minute after start-up, so a restart loop does not become a request loop. */
        private static final Duration FIRST_CHECK = Duration.ofMinutes(1);

        private static final Duration FIRST_COMPRESSION = Duration.ofMinutes(10);

        private final MetalPriceService prices;
        private final MetalPriceCompression compression;
        private final MetalPriceProperties properties;

        Scheduler(
                MetalPriceService prices,
                MetalPriceCompression compression,
                MetalPriceProperties properties) {
            this.prices = prices;
            this.compression = compression;
            this.properties = properties;
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addFixedDelayTask(
                    new FixedDelayTask(
                            prices::refreshIfDue, properties.checkInterval(), FIRST_CHECK));
            registrar.addFixedDelayTask(
                    new FixedDelayTask(
                            compression::compress,
                            // Housekeeping and idempotent, so it simply runs a few times a day.
                            MetalPriceCompression.EVERY,
                            FIRST_COMPRESSION));
        }
    }
}
