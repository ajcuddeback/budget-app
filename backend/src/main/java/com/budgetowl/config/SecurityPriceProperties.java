package com.budgetowl.config;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.security-prices.*}: where the server asks for closing prices, with which key,
 * and how often (ADR-0071).
 *
 * <p><b>The base URL and the key come from the environment and nowhere else.</b> No request, form
 * or admin setting can change where this server connects or what it sends. Both are checked here,
 * at start-up, so a typo stops the application loudly. The key is never printed: not here, not in
 * the failure, not by {@link #toString}.
 *
 * @param baseUrl {@code https} only, with a host and nothing in the user-info, query or fragment
 * @param apiKey the self-hoster's own key; empty means none, and then nothing is ever asked
 * @param schedulerEnabled the background check runs at all. Off in the test suite
 * @param checkInterval how often the background check wakes; it calls nothing while the switch is
 *     off or there is no key
 * @param refreshAfter how long after one try, successful or not, a ticker is asked for again
 * @param perRun at most this many tickers are asked for in one wake
 * @param perDay at most this many requests in any 24 hours
 * @param requestTimeout the deadline for a whole exchange, headers and body
 */
@ConfigurationProperties("budgetowl.security-prices")
public record SecurityPriceProperties(
        @DefaultValue("https://api.tiingo.com") URI baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("15m") Duration checkInterval,
        @DefaultValue("12h") Duration refreshAfter,
        @DefaultValue("100") int perRun,
        @DefaultValue("500") int perDay,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration requestTimeout) {

    /** A key fit for a header: no spaces, no line breaks, nothing a header could be split by. */
    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9._\\-]{8,200}$");

    public SecurityPriceProperties {
        MetalPriceProperties.requireSafe(baseUrl, "budgetowl.security-prices.base-url");
        apiKey = apiKey == null ? "" : apiKey.strip();
        if (!apiKey.isEmpty() && !KEY.matcher(apiKey).matches()) {
            throw new IllegalArgumentException(
                    "BUDGETOWL_SECURITY_PRICES_API_KEY must be 8-200 letters, digits, dots, dashes"
                            + " or underscores");
        }
        if (perRun < 1 || perDay < 1) {
            throw new IllegalArgumentException("budgetowl.security-prices limits must be positive");
        }
    }

    /** The host the admin console names beside the switch. */
    public String host() {
        return baseUrl.getHost().toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return "SecurityPriceProperties[host="
                + host()
                + ", key="
                + (apiKey.isEmpty() ? "none" : "set")
                + "]";
    }
}
