package com.budgetowl.debt.persistence;

import java.time.YearMonth;
import java.util.UUID;

/**
 * A month in which a debt has at least one logged payment (#176): a month that needs no assumed
 * minimum. One row per debt and month, grouped in SQL.
 */
public record PaidMonth(UUID debtId, Integer year, Integer month) {

    public YearMonth yearMonth() {
        return YearMonth.of(year, month);
    }
}
