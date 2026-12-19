package com.budgetowl.planner.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * One month of the real plan beside the same month with a scenario's changes laid over it.
 *
 * <p>Both sides come from one load and the same compute. {@code difference} is scenario less real,
 * worked out here: a client never subtracts money.
 *
 * @param bills each bill's amount for the month, on each side
 * @param income each source's expected income for the month
 * @param envelopes each envelope that counts in the month
 * @param goals each unarchived goal's monthly set-aside for the month, on each side (#136)
 * @param debtPlanExtra the debt plan's extra on each side
 * @param changes the scenario's changes with what each comes to
 * @param note why a figure should be read with care, or null
 */
public record Comparison(
        YearMonth month,
        java.util.Currency currency,
        Figures real,
        Figures scenario,
        Figures difference,
        List<Line> bills,
        List<Line> income,
        List<Line> envelopes,
        List<Line> goals,
        PlanLine debtPlanExtra,
        List<ChangeView> changes,
        Note note) {

    public Comparison {
        bills = List.copyOf(bills);
        income = List.copyOf(income);
        envelopes = List.copyOf(envelopes);
        goals = List.copyOf(goals);
        changes = List.copyOf(changes);
    }

    /**
     * What a month comes to. {@code committed} is its four parts and the two for what was spent
     * past the plan (ADR-0064); {@code left} is income less it. {@code overPlan} and {@code
     * notInPlan} are the same on both sides unless a change adds, removes or re-budgets an
     * envelope, which moves what counts as over plan or as covered.
     */
    public record Figures(
            Money income,
            Money billsExcludingDebts,
            Money envelopesAllocated,
            Money debtPayments,
            Money goalsSetAside,
            Money committed,
            Money left,
            Money overPlan,
            Money notInPlan) {

        Figures minus(Figures other) {
            return new Figures(
                    income.minus(other.income),
                    billsExcludingDebts.minus(other.billsExcludingDebts),
                    envelopesAllocated.minus(other.envelopesAllocated),
                    debtPayments.minus(other.debtPayments),
                    goalsSetAside.minus(other.goalsSetAside),
                    committed.minus(other.committed),
                    left.minus(other.left),
                    overPlan.minus(other.overPlan),
                    notInPlan.minus(other.notInPlan));
        }
    }

    /**
     * How a change shows on a line. {@code STALE}: its target is gone or its payload unreadable.
     */
    public enum Mark {
        ADDED,
        EDITED,
        REMOVED,
        STALE
    }

    /**
     * One item's amount in the month on each side. A side the item is not on is null: an added bill
     * has no real amount, a removed one no scenario amount, and a stale change neither.
     *
     * @param id the item's id; for a stale change the id it had
     * @param name for a stale change, what it was called when the change was made
     * @param debtRemoved on a removed bill that pays a debt: that debt's minimum goes with it in
     *     the scenario (#135). Null otherwise
     * @param pausedFrom on a goal's line whose scenario pauses it (a monthly amount of zero) from a
     *     month at or before this one: that month. Null otherwise (#136)
     */
    public record Line(
            UUID id,
            String name,
            Money real,
            Money scenario,
            Mark mark,
            ChangeView.DebtRemoved debtRemoved,
            YearMonth pausedFrom) {

        public Line(
                UUID id,
                String name,
                Money real,
                Money scenario,
                Mark mark,
                ChangeView.DebtRemoved debtRemoved) {
            this(id, name, real, scenario, mark, debtRemoved, null);
        }

        @Override
        public String toString() {
            return "Line[id=" + id + ", mark=" + mark + "]";
        }
    }

    /** The debt plan's extra on each side. */
    public record PlanLine(Money real, Money scenario, Mark mark) {}

    /**
     * A one-line note for the month, as a code the client words (ADR-0023), with an English
     * fallback.
     */
    public record Note(String code, String message) {}
}
