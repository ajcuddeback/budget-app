package com.budgetowl.period.service;

import com.budgetowl.bill.service.BillInputs;
import com.budgetowl.debt.service.DebtInputs;
import com.budgetowl.envelope.service.EnvelopeInputs;
import com.budgetowl.goal.service.GoalInputs;
import com.budgetowl.income.service.IncomeInputs;
import java.time.YearMonth;
import java.util.Objects;

/**
 * Everything one month's summary reads, loaded once for the caller's household (ADR-0061).
 *
 * <p>Immutable. The live endpoints build it with {@code PeriodSummaryService.load} and compute from
 * it unchanged. The planner builds it the same way and then makes a second one with a scenario's
 * changes applied; the summary compute cannot tell them apart, which is why an empty scenario
 * equals the real plan.
 */
public record PlanInputs(
        YearMonth period,
        BillInputs bills,
        IncomeInputs income,
        EnvelopeInputs envelopes,
        DebtInputs debts,
        GoalInputs goals,
        UnplannedInputs unplanned) {

    public PlanInputs {
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(bills, "bills");
        Objects.requireNonNull(income, "income");
        Objects.requireNonNull(envelopes, "envelopes");
        Objects.requireNonNull(debts, "debts");
        Objects.requireNonNull(goals, "goals");
        Objects.requireNonNull(unplanned, "unplanned");
    }

    @Override
    public String toString() {
        return "PlanInputs[period=" + period + "]";
    }
}
