package com.budgetowl.debt.service;

import java.time.YearMonth;
import java.util.UUID;

/**
 * A planned extra to record (ADR-0057).
 *
 * @param debtId the debt it is for, or null for Let the plan decide
 * @param month the month it is for: this month or a later one
 * @param amount a decimal string (ADR-0006), positive, in the debt's currency, or the base currency
 *     when the plan decides
 * @param note optional, and never a log line
 */
public record NewPlannedExtra(UUID debtId, YearMonth month, String amount, String note) {

    /** Redacted: the amount is money somebody expects to have. */
    @Override
    public String toString() {
        return "NewPlannedExtra[month=" + month + "]";
    }
}
