package com.budgetowl.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code budgetowl.logs.*}: the stored log behind Admin → Logs (docs/features/logs.md, ADR-0090).
 * Retention and levels are set in Admin and stored; only these two are configuration.
 *
 * @param captureEnabled whether log events are written to the database at all. On by default
 * @param schedulerEnabled whether the purge and the level check run on their own. Off in the test
 *     suite, which calls them itself
 * @param maxRows the hard row cap, on top of the retention days. Clamped to {@link #MINIMUM_ROWS}
 *     to {@link #MAXIMUM_ROWS} rather than refused, so a typo cannot stop the server starting
 */
@ConfigurationProperties("budgetowl.logs")
public record LogsProperties(
        @DefaultValue("true") boolean captureEnabled,
        @DefaultValue("true") boolean schedulerEnabled,
        @DefaultValue("200000") long maxRows) {

    public static final long MINIMUM_ROWS = 10_000;
    public static final long MAXIMUM_ROWS = 2_000_000;

    public LogsProperties {
        maxRows = Math.clamp(maxRows, MINIMUM_ROWS, MAXIMUM_ROWS);
    }
}
