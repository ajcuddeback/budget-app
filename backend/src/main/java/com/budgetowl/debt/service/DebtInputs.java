package com.budgetowl.debt.service;

import com.budgetowl.common.MonthTerm;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Everything the month's debt term reads, loaded once (ADR-0061).
 *
 * <p>The facts carry the {@code Debt} entity they were derived from, read and never changed; the
 * planner replaces the plan, not a debt. The plan is a value, or null for a household that has set
 * none.
 *
 * @param facts every debt of the household with the balance and terms derived for it
 * @param archived the archived debts, for the term's list of what it does not count
 * @param plan the payoff plan row, or null
 * @param book the planned extras of the household
 * @param goneDebts debts a scenario says are gone: their minimum is left out of the month's debt
 *     term (and so is their share), while the plan's extra still reads every debt. Always empty for
 *     the real plan; only the planner's overlay fills it (#135)
 */
public record DebtInputs(
        Currency base,
        List<DebtFacts> facts,
        List<MonthTerm.NotCounted> archived,
        PlanRow plan,
        PlannedExtraBook book,
        Set<UUID> goneDebts) {

    public DebtInputs {
        goneDebts = Set.copyOf(goneDebts);
    }

    /** The real plan's inputs: no debt is gone. */
    public DebtInputs(
            Currency base,
            List<DebtFacts> facts,
            List<MonthTerm.NotCounted> archived,
            PlanRow plan,
            PlannedExtraBook book) {
        this(base, facts, archived, plan, book, Set.of());
    }

    /** The same inputs with another plan: what an overlay builds. */
    public DebtInputs withPlan(PlanRow other) {
        return new DebtInputs(base, facts, archived, other, book, goneDebts);
    }

    /** The same inputs with these debts' minimums left out of the month: what an overlay builds. */
    public DebtInputs withGoneDebts(Set<UUID> gone) {
        return new DebtInputs(base, facts, archived, plan, book, gone);
    }

    @Override
    public String toString() {
        return "DebtInputs[debts=" + facts.size() + "]";
    }
}
