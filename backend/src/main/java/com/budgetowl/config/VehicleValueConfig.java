package com.budgetowl.config;

import com.budgetowl.asset.service.VehicleEstimates;
import com.budgetowl.instance.service.NhtsaVinDecoder;
import com.budgetowl.instance.service.VinDecoder;
import java.net.ProxySelector;
import java.net.http.HttpClient;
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
     * no outbound call; the test suite turns it off and calls {@link VehicleEstimates#refreshAll()}
     * itself.
     */
    @Configuration
    @ConditionalOnBooleanProperty(
            name = "budgetowl.vehicle-values.scheduler-enabled",
            matchIfMissing = true)
    static class Scheduler {

        /**
         * Not a {@code TaskScheduler} bean: Spring's scheduling registrar would find it and run the
         * other checks on it too, which is the sharing this avoids.
         */
        @Bean
        VehicleEstimateSchedule vehicleEstimateSchedule(
                VehicleEstimates estimates, VehicleValueProperties properties) {
            return new VehicleEstimateSchedule(estimates, properties.refreshEvery());
        }
    }

    /**
     * Runs the curve job on a thread of its own, as {@link HousePriceIndexConfig} does, so a pass
     * over many households never holds up another job.
     */
    static final class VehicleEstimateSchedule
            implements SmartInitializingSingleton, DisposableBean {

        /** A quarter of an hour after start-up, so a restart loop does not become a write loop. */
        private static final Duration FIRST_RUN = Duration.ofMinutes(15);

        private final VehicleEstimates estimates;
        private final Duration interval;
        private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

        VehicleEstimateSchedule(VehicleEstimates estimates, Duration interval) {
            this.estimates = estimates;
            this.interval = interval;
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("vehicle-estimates-");
        }

        @Override
        public void afterSingletonsInstantiated() {
            scheduler.initialize();
            scheduler.scheduleWithFixedDelay(
                    this::runQuietly, Instant.now().plus(FIRST_RUN), interval);
        }

        /**
         * A failed pass is retried at the next turn and is already on System health. Only the
         * exception's type is logged: a message could carry a value.
         */
        private void runQuietly() {
            try {
                estimates.refreshAll();
            } catch (RuntimeException failure) {
                LoggerFactory.getLogger(VehicleValueConfig.class)
                        .warn("Vehicle estimate refresh failed: {}", failure.getClass().getName());
            }
        }

        @Override
        public void destroy() {
            scheduler.shutdown();
        }
    }
}
