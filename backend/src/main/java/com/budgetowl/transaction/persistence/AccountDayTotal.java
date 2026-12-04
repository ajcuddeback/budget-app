package com.budgetowl.transaction.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What one account's transactions dated on one day add up to: the figure a balance is rolled
 * forward by, a day at a time, when net worth is read on every day of its history.
 *
 * <p>An account with a +50 and a -50 on one day has a row with a total of zero, which is not the
 * same as having no row: the day is the account's first known one either way.
 */
public record AccountDayTotal(UUID accountId, LocalDate date, BigDecimal total) {

    /** An amount is somebody's money and is never logged. */
    @Override
    public String toString() {
        return "AccountDayTotal[accountId=" + accountId + ", date=" + date + "]";
    }
}
