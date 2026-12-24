package com.budgetowl.config;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * {@code budgetowl.house-price-index.*}: where the server downloads the FHFA House Price Index, and
 * how often (ADR-0072).
 *
 * <p>The URL comes from the environment and nowhere else, checked at start-up by the rule every
 * outbound URL the core holds follows ({@link MetalPriceProperties#requireSafe}): {@code https}, a
 * host, no user info, query or fragment. No request, form or admin setting can change it.
 *
 * @param url the master file, the whole index as one CSV
 * @param schedulerEnabled the background check runs at all. Off in the test suite
 * @param checkInterval how often the background check wakes; it downloads nothing while the
 *     administrator's switch is off, or before a download is due
 * @param refreshAfter how long after a download that was stored the next one is due. FHFA publishes
 *     monthly, so a month
 * @param retryAfter how long after a download that failed or was refused the next try is due
 * @param requestTimeout the deadline for the whole exchange, body included
 * @param maximumSize the most the server reads; a larger file is refused unread past it
 */
@ConfigurationProperties("budgetowl.house-price-index")
public record HousePriceIndexProperties(
        @DefaultValue("https://www.fhfa.gov/hpi/download/monthly/hpi_master.csv") URI url,
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("10m") Duration checkInterval,
        @DefaultValue("30d") Duration refreshAfter,
        @DefaultValue("1d") Duration retryAfter,
        @DefaultValue("10s") Duration connectTimeout,
        @DefaultValue("120s") Duration requestTimeout,
        @DefaultValue("64MB") DataSize maximumSize) {

    public HousePriceIndexProperties {
        MetalPriceProperties.requireSafe(url, "budgetowl.house-price-index.url");
        if (maximumSize.toBytes() <= 0 || maximumSize.toBytes() > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "budgetowl.house-price-index.maximum-size must be above zero and under 2 GB");
        }
    }

    /** The host the admin console names beside the switch. */
    public String host() {
        return url.getHost().toLowerCase(Locale.ROOT);
    }
}
