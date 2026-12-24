package com.budgetowl.config;

import com.budgetowl.asset.service.VehicleEstimates;
import com.budgetowl.instance.service.NhtsaVinDecoder;
import com.budgetowl.instance.service.VinDecoder;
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
 * Wiring for vehicle values (#151, ADR-0073): the VIN decoder's HTTP client, and the job that keeps
 * estimated vehicles on their curve. The client follows <b>no redirects</b>, uses the JVM's default
 * certificate validation over HTTPS and honours the JVM's proxy settings, as {@link
 * MetalPriceConfig}'s does.
 */
@Configuration
@EnableConfigurationProperties(VehicleValueProperties.class)
public class VehicleValueConfig {

    @Bean
    VinDecoder vinDecoder(VehicleValueProperties properties) {
        HttpClient http =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(properties.connectTimeout())
                        .proxy(ProxySelector.getDefault())
                        .build();
        return new NhtsaVinDecoder(http, properties.vinBaseUrl(), properties.requestTimeout());
    }

    /**
     * The curve job, registered only when {@code scheduler-enabled} is true, the default. It makes
     * no outbound call; the test suite turns it off and calls it itself.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnBooleanProperty(
            name = "budgetowl.vehicle-values.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler implements SchedulingConfigurer {

        private static final Duration FIRST_RUN = Duration.ofMinutes(15);

        private final VehicleEstimates estimates;
        private final VehicleValueProperties properties;

        Scheduler(VehicleEstimates estimates, VehicleValueProperties properties) {
            this.estimates = estimates;
            this.properties = properties;
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addFixedDelayTask(
                    new FixedDelayTask(
                            estimates::refreshAll, properties.refreshEvery(), FIRST_RUN));
        }
    }
}
