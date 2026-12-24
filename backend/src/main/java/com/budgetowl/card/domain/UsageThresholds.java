package com.budgetowl.card.domain;

import java.math.BigDecimal;

/**
 * When the app says a credit limit is getting full: three whole percentages of the limit, each
 * strictly above the last, and whether to say anything at all. One set per household ({@code
 * card_usage_settings}, V72); a household that never changed them has {@link #DEFAULTS}.
 *
 * <p>"Above" is strict: a card at exactly 30% gets no note. {@code ck_card_usage_settings_order} is
 * the database's copy of the rule in the constructor.
 *
 * @param warningsOn false shows usage but never a note or a warning
 * @param notePercent the gentle note, 1 to 98
 * @param warningPercent the warning, above {@code notePercent}
 * @param highPercent the high warning, above {@code warningPercent}, at most 100
 */
public record UsageThresholds(
        boolean warningsOn, int notePercent, int warningPercent, int highPercent) {

    /** What every household starts with, and what one with no settings row has. */
    public static final UsageThresholds DEFAULTS = new UsageThresholds(true, 30, 50, 90);

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    public UsageThresholds {
        if (notePercent < 1
                || notePercent >= warningPercent
                || warningPercent >= highPercent
                || highPercent > 100) {
            throw new IllegalArgumentException(
                    "thresholds are whole percentages, each above the last, from 1 to 100");
        }
    }

    /**
     * The level {@code utilization} (owed ÷ limit, a ratio) has reached. Exact: the ratio is
     * compared with the percentage over a hundred, never through a binary fraction.
     */
    public UsageLevel levelOf(BigDecimal utilization) {
        if (!warningsOn || utilization == null) {
            return UsageLevel.NONE;
        }
        BigDecimal percent = utilization.multiply(HUNDRED);
        if (percent.compareTo(BigDecimal.valueOf(highPercent)) > 0) {
            return UsageLevel.HIGH;
        }
        if (percent.compareTo(BigDecimal.valueOf(warningPercent)) > 0) {
            return UsageLevel.WARNING;
        }
        if (percent.compareTo(BigDecimal.valueOf(notePercent)) > 0) {
            return UsageLevel.NOTE;
        }
        return UsageLevel.NONE;
    }

    /** The percentage a level is "above", for the sentence that names it; null for none. */
    public Integer percentOf(UsageLevel level) {
        return switch (level) {
            case NONE -> null;
            case NOTE -> notePercent;
            case WARNING -> warningPercent;
            case HIGH -> highPercent;
        };
    }
}
