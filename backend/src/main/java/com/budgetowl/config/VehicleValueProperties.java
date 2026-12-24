package com.budgetowl.config;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.vehicle-values.*}: where a VIN is decoded, and how often the depreciation curve
 * is brought up to date (#151, ADR-0073).
 *
 * <p><b>The decoder's base URL comes from the environment and nowhere else</b>, checked here at
 * start-up by the rule every outbound base URL follows ({@link MetalPriceProperties#requireSafe}).
 * No request, form or admin setting can change where the server connects.
 *
 * @param vinBaseUrl {@code https} only, with a host and nothing in the user-info, query or fragment
 * @param schedulerEnabled the curve job runs at all. Off in the test suite
 * @param refreshEvery how often the curve job wakes; it makes no outbound call
 * @param requestTimeout the deadline for a whole decode, headers and body
 */
@ConfigurationProperties("budgetowl.vehicle-values")
public record VehicleValueProperties(
        @DefaultValue("https://vpic.nhtsa.dot.gov") URI vinBaseUrl,
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("6h") Duration refreshEvery,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration requestTimeout) {

    public VehicleValueProperties {
        MetalPriceProperties.requireSafe(vinBaseUrl, "budgetowl.vehicle-values.vin-base-url");
    }

    /** The host the admin console names beside the switch. */
    public String vinHost() {
        return vinBaseUrl.getHost().toLowerCase(Locale.ROOT);
    }
}
