package com.budgetowl.advice.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One account's unplanned outflows on one day: what {@code PeriodLedgerRepository.spendingGroups}
 * sums, split by account instead of by category.
 *
 * @param outflow the sum of the negative rows, so negative
 */
public record AccountDayOutflow(UUID accountId, LocalDate date, BigDecimal outflow) {

    @Override
    public String toString() {
        return "AccountDayOutflow[accountId=" + accountId + ", date=" + date + "]";
    }
}
