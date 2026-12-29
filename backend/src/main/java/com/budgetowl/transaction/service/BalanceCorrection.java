package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.Currency;

/**
 * What Correct balance works out, and what it recorded (#133).
 *
 * @param balanceAsOf what Nightjar Budget held at the end of {@code asOf}
 * @param stated the bank's figure
 * @param difference {@code stated - balanceAsOf}; zero from a preview of a balance that matches
 * @param balance today's balance once the correction is recorded: the stated figure plus any row
 *     dated after {@code asOf}
 * @param laterEntries whether any row is dated after {@code asOf}
 * @param transaction the row that was written, or null for a preview
 */
public record BalanceCorrection(
        Currency currency,
        LocalDate asOf,
        Money balanceAsOf,
        Money stated,
        Money difference,
        Money balance,
        boolean laterEntries,
        TransactionView transaction) {

    /** Redacted: every figure here is somebody's balance. */
    @Override
    public String toString() {
        return "BalanceCorrection[asOf=" + asOf + "]";
    }
}
