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
 * @param refunds always zero since #111: inflows are not netted, and the field stays for clients
 * @param goalWithdrawals what was taken out of goals this month, offsetting spending it paid for
 * @param notCounted always empty since #111: a category covers nothing. Kept for clients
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
