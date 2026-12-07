package com.budgetowl.period.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One day's base-currency, non-transfer rows in one category (or none) that no plan record owns,
 * with the outflows and inflows summed apart. Small by construction: at most a day per row of the
 * range times the household's categories (capped at 200) plus one.
 *
 * <p>Which groups count as unplanned spending is decided in Java, once, by {@code
 * UnplannedSpending}: the query only groups, so the definition cannot be split between SQL and
 * code.
 *
 * @param outflow the sum of the negative rows, so zero or negative
 * @param inflow the sum of the positive rows, so zero or positive
 * @param outflowCount how many rows are in {@code outflow}
 */
public record SpendingGroup(
        LocalDate date, UUID categoryId, BigDecimal outflow, BigDecimal inflow, long outflowCount) {

    /** A group of whole rows: one outflow row when {@code outflow} is not zero. */
    public SpendingGroup(LocalDate date, UUID categoryId, BigDecimal outflow, BigDecimal inflow) {
        this(date, categoryId, outflow, inflow, outflow.signum() < 0 ? 1 : 0);
    }

    @Override
    public String toString() {
        return "SpendingGroup[date=" + date + "]";
    }
}
