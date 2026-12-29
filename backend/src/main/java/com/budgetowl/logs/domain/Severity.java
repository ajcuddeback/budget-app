package com.budgetowl.logs.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A log level as Nightjar Budget stores and shows it (docs/features/logs.md). On the wire as its
 * name.
 *
 * <p>Ordered from the most to the least severe, so {@link #atLeast} reads as "this or worse".
 */
public enum Severity {
    ERROR,
    WARN,
    INFO,
    DEBUG,
    TRACE;

    /** Whether an event at this level is shown by a filter whose lowest level is {@code lowest}. */
    public boolean atLeast(Severity lowest) {
        return ordinal() <= lowest.ordinal();
    }

    /** Whether a logger set to this keeps fewer lines than one set to {@code other}. */
    public boolean isQuieterThan(Severity other) {
        return ordinal() < other.ordinal();
    }

    /** Debug and Trace end by themselves (ADR-0090). Nothing quieter than Info is ever set. */
    public boolean expires() {
        return this == DEBUG || this == TRACE;
    }

    /** Logback's name for a level ({@code WARN}, {@code INFO}...), which these mirror. */
    public static Optional<Severity> fromLogback(String name) {
        if (name == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(name.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    /** Every level at or above this one, most severe first: the IN list of a filter. */
    public List<String> andWorse() {
        return Arrays.stream(values())
                .filter(level -> level.atLeast(this))
                .map(Enum::name)
                .toList();
    }
}
