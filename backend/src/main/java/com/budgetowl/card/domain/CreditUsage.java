package com.budgetowl.card.domain;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * How much of a credit limit is used (docs/features/money-flow.md, "Credit limits and usage"): the
 * one shape a card's page, the accounts list, a debt's page and the household's total all share, so
 * the figure is worked out in one place.
 *
 * <p>Plain arithmetic in one currency: {@link #of} refuses a limit in another, and a total is only
 * ever made of cards in the same currency.
 *
 * @param owed what is owed, positive while it owes; negative in credit
 * @param creditLimit positive
 * @param available {@code creditLimit − owed}: negative when over the limit, more than the limit
 *     when in credit
 * @param utilization owed ÷ limit to four places, zero when nothing is owed; above 1 when over
 * @param level against the household's thresholds; {@link UsageLevel#NONE} when they are off
 * @param levelPercent the threshold that {@code level} is above, or null for none
 */
public record CreditUsage(
        Money owed,
        Money creditLimit,
        Money available,
        BigDecimal utilization,
        UsageLevel level,
        Integer levelPercent) {

    public CreditUsage {
        Objects.requireNonNull(owed, "owed");
        Objects.requireNonNull(creditLimit, "creditLimit");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(utilization, "utilization");
        Objects.requireNonNull(level, "level");
    }

    /**
     * @param owed what is owed, in the limit's currency
     * @param creditLimit positive
     */
    public static CreditUsage of(Money owed, Money creditLimit, UsageThresholds thresholds) {
        if (!owed.currency().equals(creditLimit.currency())) {
            throw new IllegalArgumentException("usage is worked out in one currency");
        }
        if (!creditLimit.isPositive()) {
            throw new IllegalArgumentException("a credit limit is positive");
        }
        BigDecimal utilization =
                owed.isPositive()
                        ? owed.amount().divide(creditLimit.amount(), 4, RoundingMode.HALF_EVEN)
                        : BigDecimal.ZERO.setScale(4);
        UsageLevel level = thresholds.levelOf(utilization);
        return new CreditUsage(
                owed,
                creditLimit,
                creditLimit.minus(owed),
                utilization,
                level,
                thresholds.percentOf(level));
    }

    /** Redacted: what somebody owes and can borrow. */
    @Override
    public String toString() {
        return "CreditUsage[level=" + level + "]";
    }
}
