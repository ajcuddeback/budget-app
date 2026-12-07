package com.budgetowl.period.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The month's spending that no bill, envelope, debt payment or goal owns, and that comes off What's
 * left (ADR-0064).
 *
 * @param amount {@code max(0, unplanned − goalWithdrawals)}: the term {@code left} subtracts
 * @param items the {@link UnplannedSpending#LISTED_ITEMS} largest outflows, largest first
 * @param itemCount how many outflows make up the spending, listed or not
 * @param truncated whether {@code itemCount} is more than {@code items} lists
 * @param refunds what refunds in the same categories gave back this month, netted against the
 *     spending before {@code amount} is floored at zero
 * @param goalWithdrawals what was taken out of goals this month, offsetting spending it paid for
 * @param notCounted one entry per category of spending left out because a bill or an envelope of
 *     the month budgets it, with reason {@code COVERED_BY_PLAN}
 */
public record NotInPlan(
        Money amount,
        List<Item> items,
        long itemCount,
        boolean truncated,
        Money refunds,
        Money goalWithdrawals,
        List<MonthTerm.NotCounted> notCounted) {

    public NotInPlan {
        items = List.copyOf(items);
        notCounted = List.copyOf(notCounted);
    }

    /**
     * One outflow.
     *
     * @param amount positive: what left
     * @param payeeName null when the row has no payee
     */
    public record Item(
            UUID transactionId,
            LocalDate date,
            String payeeName,
            String accountName,
            Money amount) {

        /** Redacted: a payee, an amount and a date are a line of somebody's statement. */
        @Override
        public String toString() {
            return "Item[transactionId=" + transactionId + "]";
        }
    }

    @Override
    public String toString() {
        return "NotInPlan[items=" + items.size() + "]";
    }
}
