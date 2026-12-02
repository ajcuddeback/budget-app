package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.UUID;

/**
 * One row of a debt's history of terms, every dated field as it stood from {@code effectiveMonth}.
 *
 * @param effectiveMonth the first month these apply to; null for the first row, which has always
 *     applied
 * @param apr null when the rate is solved
 */
public record DebtTermsRowView(
        UUID id,
        YearMonth effectiveMonth,
        BigDecimal apr,
        Money minimumPayment,
        Money payment,
        Integer monthsLeft,
        YearMonth payoffMonth,
        Integer originalTermMonths,
        Money escrowPerPayment,
        Money insurancePerPayment,
        Money feesPerPayment,
        Money extraPerMonth) {

    /** Redacted: a rate and a payment are somebody's debt. */
    @Override
    public String toString() {
        return "DebtTermsRowView[id=" + id + "]";
    }
}
