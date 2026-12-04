package com.budgetowl.debt.service;

import com.budgetowl.common.MonthTerm;
import com.budgetowl.debt.domain.PayoffPlan;
import java.util.Currency;
import java.util.List;

/**
 * Everything the month's debt term reads, loaded once (ADR-0061).
 *
 * <p>The facts carry the {@code Debt} entity they were derived from, read and never changed; the
 * planner replaces the plan, not a debt. The plan is null for a household that has set none.
 *
 * @param facts every debt of the household with the balance and terms derived for it
 * @param archived the archived debts, for the term's list of what it does not count
 * @param plan the payoff plan row, or null
 * @param book the planned extras of the household
 */
public record DebtInputs(
        Currency base,
        List<DebtFacts> facts,
        List<MonthTerm.NotCounted> archived,
        PayoffPlan plan,
        PlannedExtraBook book) {

    /** The same inputs with another plan: what an overlay builds. */
    public DebtInputs withPlan(PayoffPlan other) {
        return new DebtInputs(base, facts, archived, other, book);
    }

    @Override
    public String toString() {
        return "DebtInputs[debts=" + facts.size() + "]";
    }
}
