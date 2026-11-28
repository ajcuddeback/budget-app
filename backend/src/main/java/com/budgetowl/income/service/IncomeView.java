package com.budgetowl.income.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.income.domain.PayKind;
import com.budgetowl.income.domain.SourceOfTruth;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One income source, with what it is worth in the period asked about.
 *
 * @param amount the plan paycheck under the terms shown — those in effect at the period's end, or
 *     the latest with no period. The low end for hourly pay
 * @param maxAmount the high-end paycheck of hourly terms; null for a fixed amount
 * @param hourlyRate null unless hourly, as are {@code minHours} and {@code maxHours}
 * @param dates the period's pay dates. <b>Two for a fortnightly wage in most months and three in
 *     some</b> — that is the month the household actually has
 * @param paychecks one per date, each with its plan figure and what arrived
 * @param expectedForPeriod the sum of each paycheck's counted figure
 * @param accountName null when the source is not attributed to an account, which is allowed
 */
public record IncomeView(
        UUID id,
        String name,
        Money amount,
        Money maxAmount,
        PayKind payKind,
        Money hourlyRate,
        BigDecimal minHours,
        BigDecimal maxHours,
        Recurrence recurrence,
        UUID accountId,
        String accountName,
        SourceOfTruth sourceOfTruth,
        boolean active,
        LocalDate startDate,
        LocalDate endDate,
        List<LocalDate> dates,
        List<PaycheckView> paychecks,
        Money expectedForPeriod,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    /**
     * Redacted, as {@code AccountView} is: a generated one carries somebody's salary, and a view is
     * one careless log statement from being printed.
     */
    @Override
    public String toString() {
        return "IncomeView[id=" + id + ", active=" + active + "]";
    }
}
