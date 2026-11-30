package com.budgetowl.api;

import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.regex.Pattern;

/**
 * What a captured log contains that a {@code *DisclosureIT} would mistake for a leaked figure.
 *
 * <p>A disclosure test searches DEBUG output for a sentinel, and a short number such as a term of
 * {@code 293} months is a coin flip against a log full of timings. {@code DebtDisclosureIT} failed
 * at random on {@code org.hibernate.session.metrics HHH000401: ... 293 ns executing 1
 * pre-partial-flushes}. That was a flaky test, not a finding, and docs/guides/testing-style.md
 * counts a flaky test as a broken one.
 *
 * <p>Each disclosure test used to strip this noise itself, and the one that left it out is the one
 * that flaked. Use this class so the next test gets it for free. Only remove what can never carry
 * user data. Anything wider makes the search weaker without saying so.
 */
final class LogNoise {

    /**
     * Hibernate's per-session statistics: counts and nanosecond timings in a fixed format. The
     * listener that writes it never sees entity state, so dropping the whole logger loses nothing.
     */
    static final String SESSION_METRICS_LOGGER = "org.hibernate.session.metrics";

    /**
     * A number directly followed by a time unit. A leaked figure keeps whatever is printed next to
     * it ({@code originalTermMonths=293}, {@code "escrowPerPayment":"487.31"}), and none of that is
     * a time unit, so masking these hides no leak.
     */
    private static final Pattern DURATION =
            Pattern.compile(
                    "\\b\\d+(?:\\.\\d+)? ?(?:ns|µs|us|ms|s|nanoseconds|microseconds|milliseconds"
                            + "|seconds)\\b");

    private LogNoise() {}

    /** True for an event whose logger only ever emits timings and counts. */
    static boolean isTimingsOnly(ILoggingEvent event) {
        return SESSION_METRICS_LOGGER.equals(event.getLoggerName());
    }

    /** The line with every duration replaced by {@code {duration}}. */
    static String withoutDurations(String line) {
        return DURATION.matcher(line).replaceAll("{duration}");
    }
}
