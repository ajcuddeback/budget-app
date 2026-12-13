package com.budgetowl.period.service;

import com.budgetowl.common.Money;
import com.budgetowl.period.persistence.SpendingGroup;
import com.budgetowl.period.persistence.SpendingItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * <b>The one definition</b> of unplanned spending (ADR-0064): money that left for things nothing in
 * the plan owns. {@code What's left} takes it off as {@code notInPlan}, and the weekly check-in's
 * {@code unbudgeted} is this same rule over a week (ADR-0040).
 *
 * <pre>
 * unplanned(from, to) = Σ −t.amount over base-currency, non-transfer outflows that no bill
 *     payment, debt payment, goal contribution, envelope entry, paycheck or asset sale owns, and
 *     that are not interest or a fee on a card that is a debt in the plan
 * </pre>
 *
 * <p><b>A category is a label and carries no logic (#111, the owner's decision).</b> Only ownership
 * counts: a row belongs to an envelope when an envelope entry owns it, to a bill when a payment is
 * attached, and so on. A row merely <em>filed</em> under an envelope's or a bill's category is not
 * owned and counts in full. Inflows are not netted: without categories a refund cannot be told from
 * an unmarked paycheck, and netting the paycheck would overstate what is left, the unsafe
 * direction.
 *
 * <p>The query that feeds this ({@code PeriodLedgerRepository.spendingGroups}) applies the filters
 * that cannot be argued with and groups; a check-in draft's answers are applied through {@link
 * #adjusted}, so "with the answers applied" cannot disagree with "as the ledger stands".
 *
 * <p>No database, no clock: {@code UnplannedSpendingTest} exercises the rule on its own.
 */
public final class UnplannedSpending {

    /** How many items the breakdown lists; the rest are counted and summed, not listed. */
    public static final int LISTED_ITEMS = 50;

    private final Currency currency;

    public UnplannedSpending(Currency currency) {
        this.currency = Objects.requireNonNull(currency, "currency");
    }

    /** What the groups' rows on {@code date} add: outflows only, positive. Inflows add nothing. */
    private static BigDecimal outflow(SpendingGroup group) {
        return group.outflow().negate();
    }

    /** The groups' total over {@code [from, to]}, before any answer is applied. */
    public Money between(Collection<SpendingGroup> groups, LocalDate from, LocalDate to) {
        BigDecimal total = BigDecimal.ZERO;
        if (!to.isBefore(from)) {
            for (SpendingGroup group : groups) {
                if (!group.date().isBefore(from) && !group.date().isAfter(to)) {
                    total = total.add(outflow(group));
                }
            }
        }
        return Money.of(total, currency);
    }

    /**
     * {@code total} with one row's answer applied. A row an answer attaches to a bill, envelope or
     * goal is owned from then on, so it leaves the total; a category answer changes nothing,
     * because a category is only a label.
     *
     * @param wasCounted whether the row is among the groups at all (unattached, base currency)
     */
    public Money adjusted(
            Money total,
            LocalDate from,
            LocalDate to,
            LocalDate date,
            BigDecimal amount,
            boolean attachedAfter,
            boolean wasCounted) {
        if (!wasCounted
                || !attachedAfter
                || amount.signum() >= 0
                || date.isBefore(from)
                || date.isAfter(to)) {
            return total;
        }
        return total.minus(Money.of(amount.negate(), currency));
    }

    /**
     * The month's {@code notInPlan} with the items behind it, from the groups, the largest items
     * and what was withdrawn from goals (ADR-0064):
     *
     * <pre>
     * notInPlan = max(0, unplanned − goalWithdrawals)
     * </pre>
     *
     * Money taken out of a goal pays for spending, so it offsets the spending it paid for and is
     * not counted twice: once as the spending and once as the goal's money. {@code refunds} and
     * {@code notCounted} stay in the response for older clients and are always zero and empty.
     *
     * @param items the largest unowned outflows of the month, largest first; at most {@link
     *     #LISTED_ITEMS} are listed
     * @param goalWithdrawals what was withdrawn from goals in the month, zero or positive
     */
    public NotInPlan notInPlan(
            YearMonth month,
            Collection<SpendingGroup> groups,
            List<SpendingItem> items,
            BigDecimal goalWithdrawals) {
        BigDecimal outflows = BigDecimal.ZERO;
        long count = 0;
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        for (SpendingGroup group : groups) {
            if (group.date().isBefore(from) || group.date().isAfter(to)) {
                continue;
            }
            outflows = outflows.add(outflow(group));
            if (group.outflow().signum() < 0) {
                count += group.outflowCount();
            }
        }
        Money withdrawn = Money.of(goalWithdrawals, currency);
        Money amount = Money.of(outflows, currency).minus(withdrawn);
        if (!amount.isPositive()) {
            amount = Money.zero(currency);
        }
        List<NotInPlan.Item> listed = new ArrayList<>();
        for (SpendingItem item : items) {
            if (listed.size() == LISTED_ITEMS) {
                break;
            }
            listed.add(
                    new NotInPlan.Item(
                            item.transactionId(),
                            item.date(),
                            item.payeeName(),
                            item.accountName(),
                            Money.of(item.amount().negate(), currency)));
        }
        return new NotInPlan(
                amount,
                listed,
                count,
                count > listed.size(),
                Money.zero(currency),
                withdrawn,
                List.of());
    }

    @Override
    public String toString() {
        return "UnplannedSpending[" + currency + "]";
    }
}
