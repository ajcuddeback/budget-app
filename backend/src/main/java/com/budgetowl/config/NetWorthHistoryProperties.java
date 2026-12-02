package com.budgetowl.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.net-worth-history.*}: how often the background rebuild of net worth history
 * wakes (docs/features/net-worth-history.md, ADR-0055).
 *
 * @param schedulerEnabled the rebuild runs at all. Off in the test suite, so a test decides when
 *     the job runs and nothing rebuilds behind its back
 * @param checkInterval how long after one run the next begins. A run with nothing stale is one
 *     small query
 */
@ConfigurationProperties("budgetowl.net-worth-history")
public record NetWorthHistoryProperties(
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("3m") Duration checkInterval) {

    public NetWorthHistoryProperties {
        if (checkInterval.isNegative() || checkInterval.isZero()) {
            throw new IllegalArgumentException(
                    "budgetowl.net-worth-history.check-interval must be above zero");
        }
    }
}
