package com.budgetowl.period.service;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.category.domain.CategoryKind;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.period.persistence.CategoryRow;
import com.budgetowl.period.persistence.SpendingGroup;
import com.budgetowl.period.persistence.SpendingItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * <b>The one definition</b> of unplanned spending (ADR-0064): money that left for things the
 * month's plan had not already set aside. {@code What's left} takes it off as {@code notInPlan},
 * and the weekly check-in's {@code unbudgeted} is this same rule over a week (ADR-0040).
 *
 * <pre>
 * unplanned(from, to) = −Σ t.amount over base-currency, non-transfer rows that no bill payment,
 *     debt payment, goal contribution, envelope entry, paycheck or asset sale owns, and that are
 *     not interest or a fee on a card that is a debt in the plan, where
 *     t's category is EXPENSE (net of refunds), or t is uncategorised and t.amount &lt; 0,
 *     and neither t's category nor its parent is budgeted in t's month
 *     (an unarchived envelope's category, or a bill's with an unskipped occurrence)
 * </pre>
 *
 * <p>The query that feeds this ({@code PeriodLedgerRepository.spendingGroups}) applies only the
 * filters that cannot be argued with and groups. Every judgement about a category is {@link #of},
 * here, in Java, once; a check-in draft's answers are applied through the same method ({@link
 * #adjusted}), so "with the answers applied" cannot disagree with "as the ledger stands".
 *
 * <p>No database, no clock: {@code UnplannedSpendingTest} exercises each exclusion on its own,
 * because one test that "spending returns a number" passes while an exclusion is missing.
 */
public final class UnplannedSpending {

    /** How many items the breakdown lists; the rest are counted and summed, not listed. */
    public static final int LISTED_ITEMS = 50;

    private final Currency currency;
    private final Map<UUID, CategoryRow> categories;
    private final Map<YearMonth, Set<UUID>> budgeted;

    /**
     * @param categories every category of the household, by id
     * @param budgeted per month, the categories an envelope or a bill of that month already budgets
     */
    public UnplannedSpending(
            Currency currency,
            Map<UUID, CategoryRow> categories,
            Map<YearMonth, Set<UUID>> budgeted) {
        this.currency = Objects.requireNonNull(currency, "currency");
        this.categories = Map.copyOf(categories);
        Map<YearMonth, Set<UUID>> copy = new HashMap<>();
        budgeted.forEach((month, ids) -> copy.put(month, Set.copyOf(ids)));
        this.budgeted = Map.copyOf(copy);
    }

    /** Per month, the categories budgeted: the plan's own, for the check-in's fingerprint. */
    public Map<YearMonth, Set<UUID>> budgeted() {
        return budgeted;
    }

    /**
     * The categories a month's bills budget: each bill's, when it has an occurrence the household
     * has not skipped. The same reading the bills term is summed from.
     */
    public static Set<UUID> budgetedByBills(BillsForPeriod due) {
        Set<UUID> categories = new HashSet<>();
        for (BillView bill : due.bills()) {
            if (bill.categoryId() == null) {
                continue;
            }
            for (OccurrenceView occurrence : bill.occurrences()) {
                if (occurrence.status() != OccurrenceStatus.SKIPPED) {
                    categories.add(bill.categoryId());
                    break;
                }
            }
        }
        return categories;
    }

    /**
     * Every category that spending in is already in the plan: the budgeted ones and their
     * sub-categories.
     */
    public static Set<UUID> covered(Map<UUID, CategoryRow> categories, Set<UUID> budgeted) {
        Set<UUID> covered = new HashSet<>(budgeted);
        for (CategoryRow category : categories.values()) {
            if (category.parentId() != null && budgeted.contains(category.parentId())) {
                covered.add(category.id());
            }
        }
        return covered;
    }

    /**
     * What one amount filed under one category on one day adds to unplanned spending: positive for
     * money out, negative for a refund, zero for anything the rule leaves out.
     *
     * @param categoryId null for uncategorised
     * @param amount signed, as the ledger stores it
     */
    public BigDecimal of(LocalDate date, UUID categoryId, BigDecimal amount) {
        if (categoryId == null) {
            // An uncategorised outflow is spending nobody has explained yet; an uncategorised
            // deposit is not netted, because it may well be the salary (accepted risk).
            return amount.signum() < 0 ? amount.negate() : BigDecimal.ZERO;
        }
        CategoryRow category = categories.get(categoryId);
        if (category == null || category.kind() != CategoryKind.EXPENSE) {
            return BigDecimal.ZERO;
        }
        if (isCovered(YearMonth.from(date), category)) {
            // Rent is in `left` as a bill and groceries as an envelope. Counting them again as
            // unplanned would count them twice.
            return BigDecimal.ZERO;
        }
        return amount.negate();
    }

    private boolean isCovered(YearMonth month, CategoryRow category) {
        Set<UUID> inPlan = budgeted.getOrDefault(month, Set.of());
        return inPlan.contains(category.id())
                || (category.parentId() != null && inPlan.contains(category.parentId()));
    }

    /** The groups' total over {@code [from, to]}, before any answer is applied. */
    public Money between(Collection<SpendingGroup> groups, LocalDate from, LocalDate to) {
        BigDecimal total = BigDecimal.ZERO;
        if (!to.isBefore(from)) {
            for (SpendingGroup group : groups) {
                if (!group.date().isBefore(from) && !group.date().isAfter(to)) {
                    total =
                            total.add(of(group.date(), group.categoryId(), group.outflow()))
                                    .add(of(group.date(), group.categoryId(), group.inflow()));
                }
            }
        }
        return Money.of(total, currency);
    }

    /**
     * {@code total} with one row's answer applied: its contribution as it stands taken out, and its
     * contribution as answered put back. A row the answer attaches to a bill counts nothing.
     *
     * @param wasCounted whether the row is among the groups at all (unattached, base currency)
     */
    public Money adjusted(
            Money total,
            LocalDate from,
            LocalDate to,
            LocalDate date,
            BigDecimal amount,
            UUID categoryBefore,
            UUID categoryAfter,
            boolean attachedAfter,
            boolean wasCounted) {
        if (!wasCounted || date.isBefore(from) || date.isAfter(to)) {
            return total;
        }
        BigDecimal before = of(date, categoryBefore, amount);
        BigDecimal after = attachedAfter ? BigDecimal.ZERO : of(date, categoryAfter, amount);
        return total.plus(Money.of(after.subtract(before), currency));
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
     * not counted twice: once as the spending and once as the goal's money.
     *
     * @param items the largest outflows of the month that are not in a covered category, largest
     *     first; at most {@link #LISTED_ITEMS} are listed
     * @param goalWithdrawals what was withdrawn from goals in the month, zero or positive
     */
    public NotInPlan notInPlan(
            YearMonth month,
            Collection<SpendingGroup> groups,
            List<SpendingItem> items,
            BigDecimal goalWithdrawals) {
        BigDecimal outflows = BigDecimal.ZERO;
        BigDecimal refunds = BigDecimal.ZERO;
        long count = 0;
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        Map<UUID, String> coveredSeen = new TreeMap<>();
        for (SpendingGroup group : groups) {
            if (group.date().isBefore(from) || group.date().isAfter(to)) {
                continue;
            }
            BigDecimal out = of(group.date(), group.categoryId(), group.outflow());
            BigDecimal in = of(group.date(), group.categoryId(), group.inflow());
            outflows = outflows.add(out);
            refunds = refunds.add(in.negate());
            if (out.signum() > 0) {
                count += group.outflowCount();
            }
            CategoryRow category =
                    group.categoryId() == null ? null : categories.get(group.categoryId());
            if (category != null
                    && category.kind() == CategoryKind.EXPENSE
                    && isCovered(month, category)
                    && (group.outflow().signum() != 0 || group.inflow().signum() != 0)) {
                coveredSeen.put(category.id(), category.name());
            }
        }
        Money net = Money.of(outflows.subtract(refunds), currency);
        Money withdrawn = Money.of(goalWithdrawals, currency);
        Money amount = net.minus(withdrawn);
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
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>();
        coveredSeen.entrySet().stream()
                .sorted(
                        Comparator.comparing(
                                (Map.Entry<UUID, String> entry) ->
                                        entry.getValue().toLowerCase(Locale.ROOT)))
                .forEach(
                        entry ->
                                notCounted.add(
                                        new MonthTerm.NotCounted(
                                                entry.getKey(),
                                                entry.getValue(),
                                                MonthTerm.Reason.COVERED_BY_PLAN)));
        return new NotInPlan(
                amount,
                listed,
                count,
                count > listed.size(),
                Money.of(refunds, currency),
                withdrawn,
                notCounted);
    }

    @Override
    public String toString() {
        return "UnplannedSpending[categories=" + categories.size() + "]";
    }
}
