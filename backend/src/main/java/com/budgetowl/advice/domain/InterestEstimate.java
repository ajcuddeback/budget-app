package com.budgetowl.advice.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Objects;

/**
 * About how much interest a card's balance would cost if it is not paid by the due date
 * (docs/features/money-flow.md, "Tips"; #31): the balance, at the card's APR, for as long as it has
 * been carried by then.
 *
 * <pre>
 * days     = Σ owedᵢ × (dueDate − dateᵢ) ÷ Σ owedᵢ, rounded, at least 1   (each unpaid item's age)
 * interest = balance × apr ÷ 100 × days ÷ 365, rounded to a whole unit
 * </pre>
 *
 * <p>Part of the balance that no unpaid item explains (spending from before card items were kept,
 * or an opening balance) is counted as {@link #UNKNOWN_AGE_DAYS} days old. It is an estimate and
 * every surface says "about": a card charges on its own daily balance and statement dates, which
 * the app does not have. The figure is always shown with the arithmetic that made it.
 *
 * @param balance what the card owes, positive
 * @param apr the card's APR, a percentage
 * @param days the balance's average age by the due date, in days
 * @param interest about what not paying would cost, a whole unit
 */
public record InterestEstimate(BigDecimal balance, BigDecimal apr, int days, BigDecimal interest) {

    /** The age given to the part of a balance no unpaid item explains: one statement. */
    public static final int UNKNOWN_AGE_DAYS = 30;

    private static final BigDecimal DAYS_IN_A_YEAR = BigDecimal.valueOf(365);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * One unpaid item.
     *
     * @param owed what is still owed on it, positive
     */
    public record Carried(LocalDate date, BigDecimal owed) {

        public Carried {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(owed, "owed");
        }

        @Override
        public String toString() {
            return "Carried[date=" + date + "]";
        }
    }

    /**
     * @param balance what the card owes; must be positive
     * @param items its unpaid items, any order
     */
    public static InterestEstimate of(
            BigDecimal balance, BigDecimal apr, Collection<Carried> items, LocalDate dueDate) {
        if (balance.signum() <= 0) {
            throw new IllegalArgumentException("only a card that owes something carries interest");
        }
        BigDecimal weighted = BigDecimal.ZERO;
        BigDecimal explained = BigDecimal.ZERO;
        for (Carried item : items) {
            if (item.owed().signum() <= 0) {
                continue;
            }
            long age = Math.max(1, ChronoUnit.DAYS.between(item.date(), dueDate));
            weighted = weighted.add(item.owed().multiply(BigDecimal.valueOf(age)));
            explained = explained.add(item.owed());
        }
        BigDecimal unexplained = balance.subtract(explained);
        if (unexplained.signum() > 0) {
            weighted = weighted.add(unexplained.multiply(BigDecimal.valueOf(UNKNOWN_AGE_DAYS)));
            explained = explained.add(unexplained);
        }
        int days = Math.max(1, weighted.divide(explained, 0, RoundingMode.HALF_UP).intValueExact());
        BigDecimal interest =
                balance.multiply(apr)
                        .multiply(BigDecimal.valueOf(days))
                        .divide(HUNDRED.multiply(DAYS_IN_A_YEAR), 0, RoundingMode.HALF_UP);
        return new InterestEstimate(balance, apr, days, interest);
    }

    /** Amounts are the household's. */
    @Override
    public String toString() {
        return "InterestEstimate[days=" + days + "]";
    }
}
