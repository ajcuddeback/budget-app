package com.budgetowl.config;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.metal-prices.*}: where the server asks for spot prices, and how often
 * (ADR-0050).
 *
 * <p><b>The base URL comes from the environment and nowhere else.</b> No request, form or admin
 * setting can change where this server connects, which is what keeps the one outbound call the core
 * makes from being a server-side request forgery. It is checked here, at start-up, so a typo stops
 * the application loudly rather than sending a request somewhere unintended.
 *
 * @param baseUrl {@code https} only, with a host and nothing in the user-info, query or fragment
 * @param schedulerEnabled the background check runs at all. Off in the test suite, so no test can
 *     reach the internet whatever it switches on
 * @param checkInterval how often the background check wakes; it calls nothing while the
 *     administrator's switch is off
 * @param refreshAfter how old a stored price must be before it is fetched again
 * @param retryAfter how long a failed fetch waits before the next try
 */
@ConfigurationProperties("budgetowl.metal-prices")
public record MetalPriceProperties(
        @DefaultValue("https://api.gold-api.com") URI baseUrl,
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("5m") Duration checkInterval,
        @DefaultValue("4h") Duration refreshAfter,
        @DefaultValue("30m") Duration retryAfter,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration requestTimeout) {

    public MetalPriceProperties {
        requireSafe(baseUrl);
    }

    /** The host the admin console names beside the switch. */
    public String host() {
        return baseUrl.getHost().toLowerCase(Locale.ROOT);
    }

    static void requireSafe(URI url) {
        if (url == null || !"https".equalsIgnoreCase(url.getScheme())) {
            throw new IllegalArgumentException("budgetowl.metal-prices.base-url must be https");
        }
        if (url.getHost() == null || url.getHost().isBlank()) {
            throw new IllegalArgumentException("budgetowl.metal-prices.base-url needs a host");
        }
        if (url.getRawUserInfo() != null
                || url.getRawQuery() != null
                || url.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    "budgetowl.metal-prices.base-url may not carry user info, a query or a"
                            + " fragment");
        }
    }
}
