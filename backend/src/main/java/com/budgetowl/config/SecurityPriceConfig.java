package com.budgetowl.config;

import com.budgetowl.instance.service.SecurityPriceService;
import com.budgetowl.instance.service.SecurityPriceSource;
import com.budgetowl.instance.service.TiingoPriceSource;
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
 * Wiring for investment prices (ADR-0071): the HTTP client, and the background check that uses it.
 * The client follows <b>no redirects</b>, uses the JVM's default certificate validation over HTTPS
 * (the only scheme {@link SecurityPriceProperties} accepts) and honours the JVM's proxy settings,
 * as {@link MetalPriceConfig}'s does.
 */
@Configuration
@EnableConfigurationProperties(SecurityPriceProperties.class)
public class SecurityPriceConfig {

    @Bean
    SecurityPriceSource securityPriceSource(SecurityPriceProperties properties, Clock clock) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(properties.connectTimeout())
                        .proxy(ProxySelector.getDefault())
                        .build();
        return new TiingoPriceSource(
                http,
                properties.baseUrl(),
                properties.apiKey(),
                properties.requestTimeout(),
                clock);
    }

    /**
     * The background check, registered only when {@code scheduler-enabled} is true, the default.
     * The test suite turns it off, so no test can make a request whatever it switches on.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnBooleanProperty(
            name = "budgetowl.security-prices.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler implements SchedulingConfigurer {

        /** Two minutes after start-up, so a restart loop does not become a request loop. */
        private static final Duration FIRST_CHECK = Duration.ofMinutes(2);

        private final SecurityPriceService prices;
        private final SecurityPriceProperties properties;

        Scheduler(SecurityPriceService prices, SecurityPriceProperties properties) {
            this.prices = prices;
            this.properties = properties;
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addFixedDelayTask(
                    new FixedDelayTask(
                            prices::refreshIfDue, properties.checkInterval(), FIRST_CHECK));
        }
    }
}
