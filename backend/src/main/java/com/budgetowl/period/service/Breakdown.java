package com.budgetowl.period.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.debt.service.PlannedExtraView;
import com.budgetowl.envelope.service.OverPlan;
import java.util.List;
import java.util.UUID;

/**
 * The four parts of a month's committed figure, each with the items it adds up and the items of
 * that kind it leaves out (ADR-0049), and the two parts ADR-0064 added for what was spent past the
 * plan. Each part's amount is the figure the summary sums.
 *
 * @param overPlan envelopes spent past their allocations, envelope by envelope
 * @param notInPlan spending no bill, envelope, debt payment or goal owns, with its items
 */
public record Breakdown(
        MonthTerm bills,
        MonthTerm envelopes,
        DebtPayments debtPayments,
        MonthTerm goals,
        OverPlan overPlan,
        NotInPlan notInPlan) {

    @Override
    public String toString() {
        return "Breakdown[redacted]";
    }

    /**
     * Every base-currency debt in the plan: at its bill's amount where this month's bills carry the
     * minimum, else at the minimum, plus the payoff plan's extra (ADR-0052).
     *
     * @param planExtra the plan's monthly extra beyond its minimums, counted in {@code amount} but
     *     not one of {@code items}; null when the plan has none
     * @param plannedExtras the month's planned extras (ADR-0057), each counted in {@code amount} by
     *     its {@code counted}, and not one of {@code items}. Empty when the month has none
     */
    public record DebtPayments(
            Money amount,
            List<DebtPayment> items,
            List<MonthTerm.NotCounted> notCounted,
            Money planExtra,
            List<PlannedExtra> plannedExtras) {

        public DebtPayments {
            items = List.copyOf(items);
            notCounted = List.copyOf(notCounted);
            plannedExtras = List.copyOf(plannedExtras);
        }

        /** A month with no planned extras. */
        public DebtPayments(
                Money amount,
                List<DebtPayment> items,
                List<MonthTerm.NotCounted> notCounted,
                Money planExtra) {
            this(amount, items, notCounted, planExtra, List.of());
        }

        @Override
        public String toString() {
            return "DebtPayments[items=" + items.size() + "]";
        }
    }

    /**
     * @param billId the bill that pays it this month, or null when it counts as its minimum
     */
    public record DebtPayment(
            UUID debtId, String name, Money amount, UUID billId, String billName) {

        @Override
        public String toString() {
            return "DebtPayment[debtId=" + debtId + "]";
        }
    }

    /**
     * A planned extra in the month (ADR-0057).
     *
     * @param debtId the debt it was planned for, or null for Let the plan decide
     * @param debtName that debt's name, or null
     * @param target where the money goes now: the debt, or for Let the plan decide the top rung
     * @param amount what was planned
     * @param counted the part the plan can spend, and the only part counted in the month's debt
     *     payments, committed and left: whether it has been paid yet or not, because logging a
     *     payment never moves What's left
     */
    public record PlannedExtra(
            UUID id,
            UUID debtId,
            String debtName,
            PlannedExtraView.Target target,
            Money amount,
            Money counted) {

        @Override
        public String toString() {
            return "PlannedExtra[id=" + id + "]";
        }
    }
}
