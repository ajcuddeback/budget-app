package com.budgetowl.advice.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * How far the month is over, and where that came from (docs/features/money-flow.md, "Over by").
 *
 * <p>{@code amount = fromSpending + planned}, and {@code fromSpending = Σ accounts.amount +
 * notFromAnAccount}. Nothing here moves money: these are figures worked out from the plan and the
 * ledger, and every surface says so.
 *
 * @param amount {@code −left}: how much more the month needs than its income
 * @param fromSpending the part made of spending past the plan, at most {@code overPlan + notInPlan}
 * @param planned the rest: the plan itself needs more than the expected income. No money has moved
 *     for it
 * @param notFromAnAccount spending past the plan recorded in envelopes without an account
 * @param accounts where the spending past the plan is, largest first
 */
public record OverBy(
        Money amount,
        Money fromSpending,
        Money planned,
        Money notFromAnAccount,
        List<Line> accounts) {

    public OverBy {
        accounts = List.copyOf(accounts);
    }

    /**
     * One account's share.
     *
     * @param amount how much of the spending past the plan is in this account
     * @param coverFrom for a bank account: a savings account holding at least {@code amount}, or
     *     null. Advice only; moving it is a transfer the person makes
     * @param dueDate for a card in the current month: its next due date, or null without a due day
     * @param owed for a card in the current month: what it owes in all, else null
     * @param incomeCovers for a card with a due date: whether a checking account's balance and the
     *     pay expected in it before the due date, less the bills due first, pay what the card owes
     *     by then. False is the flag: interest may start. Null when it cannot be judged
     */
    public record Line(
            UUID accountId,
            String accountName,
            AccountType accountType,
            Money amount,
            CoverFrom coverFrom,
            LocalDate dueDate,
            Money owed,
            Boolean incomeCovers) {

        @Override
        public String toString() {
            return "Line[accountId=" + accountId + "]";
        }
    }

    /** A savings account that could cover a bank account's share. */
    public record CoverFrom(UUID accountId, String accountName, Money balance) {

        @Override
        public String toString() {
            return "CoverFrom[accountId=" + accountId + "]";
        }
    }

    @Override
    public String toString() {
        return "OverBy[accounts=" + accounts.size() + "]";
    }
}
