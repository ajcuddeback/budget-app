package com.budgetowl.card.domain;

/**
 * How full a credit limit is, against the household's {@link UsageThresholds}
 * (docs/features/money-flow.md, "Credit limits and usage"). The words for each are the client's.
 */
public enum UsageLevel {
    /** At or below the first threshold, or the household switched the notes off. */
    NONE,
    /** Above the first threshold (30% unless moved): a gentle note. */
    NOTE,
    /** Above the second (50%): a warning. */
    WARNING,
    /** Above the third (90%): close to the limit, or past it. */
    HIGH
}
