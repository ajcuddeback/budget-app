package com.budgetowl.logs.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * What the viewer asked to see (docs/features/logs.md, API "Filters"). Built only through {@link
 * #of}, which bounds it, so the repository never sees an unbounded query.
 *
 * @param lowest the least severe level shown, or null for every level
 * @param area one area, or null for all
 * @param text matched case-insensitively against the message and the logger, as text; or null
 * @param correlationId one request or job run, or null
 */
public record LogFilter(
        Instant from,
        Instant to,
        Severity lowest,
        LogArea area,
        String text,
        String correlationId) {

    /** The default window, and the owner's words: "Logs should default to 14 day period". */
    public static final Duration DEFAULT_WINDOW = Duration.ofDays(14);

    /** The widest window one request may ask for, which is also the longest retention. */
    public static final Duration MAXIMUM_WINDOW = Duration.ofDays(90);

    public static final int MAXIMUM_TEXT = 100;

    public LogFilter {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.isBefore(to) || Duration.between(from, to).compareTo(MAXIMUM_WINDOW) > 0) {
            throw new IllegalArgumentException("a log window is positive and at most 90 days");
        }
        if (text != null && (text.isBlank() || text.length() > MAXIMUM_TEXT)) {
            throw new IllegalArgumentException("a log search is 1 to 100 characters");
        }
        if (correlationId != null && !CorrelationIds.isValid(correlationId)) {
            throw new IllegalArgumentException("a correlation id is 1 to 64 of [A-Za-z0-9-]");
        }
    }

    /**
     * {@code text} as a {@code LIKE} pattern that matches it literally: {@code %}, {@code _} and
     * the escape character itself are escaped, so a search is never a pattern (no LIKE injection).
     */
    public String likePattern() {
        if (text == null) {
            return null;
        }
        String escaped = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
