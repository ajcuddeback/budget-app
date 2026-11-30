package com.budgetowl.period.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import java.util.List;
import java.util.UUID;

/**
 * The four parts of a month's committed figure, each with the items it adds up and the items of
 * that kind it leaves out (ADR-0049). Each part's amount is the figure the summary sums.
 */
public record Breakdown(
        MonthTerm bills, MonthTerm envelopes, DebtPayments debtPayments, MonthTerm goals) {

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
     */
    public record DebtPayments(
            Money amount,
            List<DebtPayment> items,
            List<MonthTerm.NotCounted> notCounted,
            Money planExtra) {

        public DebtPayments {
            items = List.copyOf(items);
            notCounted = List.copyOf(notCounted);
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
}
