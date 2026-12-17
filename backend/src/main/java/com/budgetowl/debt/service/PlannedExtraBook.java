package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A household's planned extras and what has been paid against them, read once for a request
 * (ADR-0057). The projection, the budget and the screens all read this one object, so they cannot
 * disagree about what a row means.
 *
 * <p><b>What a row counts</b>, by the month it is for relative to {@code current}:
 *
 * <ul>
 *   <li>a past month: nothing. The logged payments already moved the balance the plan starts from;
 *   <li>the current month: {@code max(0, amount − Σ linked parts)}. A payment that fulfils the row
 *       is the same money, and this is what stops both counting;
 *   <li>a future month: the whole amount.
 * </ul>
 *
 * @param rows every row of the household, in the order they were added within a month
 * @param linkedThisMonthByDebt what the payments dated in the current month carry of planned
 *     extras, per debt. The projection takes it out of what it treats as already spent from the
 *     regular month, because the row accounts for it
 */
public record PlannedExtraBook(
        YearMonth current, List<Row> rows, Map<UUID, BigDecimal> linkedThisMonthByDebt) {

    public PlannedExtraBook {
        rows = List.copyOf(rows);
        linkedThisMonthByDebt = Map.copyOf(linkedThisMonthByDebt);
    }

    /**
     * One planned extra.
     *
     * @param debtId the debt, or null for Let the plan decide
     * @param paid the parts of the payments linked to it, in any month
     */
    public record Row(
            UUID id,
            UUID debtId,
            YearMonth month,
            BigDecimal amount,
            String note,
            long version,
            BigDecimal paid,
            Instant createdAt) {

        @Override
        public String toString() {
            return "PlannedExtraBook.Row[id=" + id + ", month=" + month + "]";
        }
    }

    /** A household that has planned nothing. */
    public static PlannedExtraBook empty(YearMonth current) {
        return new PlannedExtraBook(current, List.of(), Map.of());
    }

    /** The same book with one row left out: the plan as it reads before that row is written. */
    public PlannedExtraBook without(UUID rowId) {
        if (rowId == null) {
            return this;
        }
        return new PlannedExtraBook(
                current,
                rows.stream().filter(row -> !row.id().equals(rowId)).toList(),
                linkedThisMonthByDebt);
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** What is left of {@code row} to pay: never negative. */
    public Money remaining(Row row, Currency currency) {
        Money left = Money.of(row.amount(), currency).minus(Money.of(row.paid(), currency));
        return left.isPositive() ? left : Money.zero(currency);
    }

    /** What the plan may count of {@code row}, before any rung's room is considered. */
    public Money counted(Row row, Currency currency) {
        if (row.month().isBefore(current)) {
            return Money.zero(currency);
        }
        return row.month().equals(current)
                ? remaining(row, currency)
                : Money.of(row.amount(), currency);
    }

    /** What payments this month carry of planned extras, for one debt. */
    public Money linkedThisMonth(UUID debtId, Currency currency) {
        BigDecimal part = linkedThisMonthByDebt.get(debtId);
        return part == null ? Money.zero(currency) : Money.of(part, currency);
    }

    /**
     * The rows one currency's ladder reads.
     *
     * <p>A Let-the-plan-decide row is in the base currency and joins its pool. A debt's row is
     * added to that debt while it is in {@code ladderIds}; for a debt the household has paid off it
     * rolls on, so it joins the pool; and for an archived debt, or one that does not exist, it is
     * dropped.
     *
     * @param currency the ladder's currency
     * @param takesPool whether this is the household's base currency, which the pool belongs to
     * @param debts every debt the household has, by id; archived ones included or not
     * @param ladderIds the debts this ladder ranks
     */
    PlannedExtras forLadder(
            Currency currency, boolean takesPool, Map<UUID, DebtFacts> debts, Set<UUID> ladderIds) {
        if (rows.isEmpty()) {
            return PlannedExtras.NONE;
        }
        PlannedExtras.Builder builder = PlannedExtras.in(currency);
        for (Row row : rows) {
            if (row.month().isBefore(current)) {
                continue;
            }
            if (row.debtId() == null) {
                if (takesPool) {
                    builder.add(row.month(), null, counted(row, currency));
                }
                continue;
            }
            DebtFacts facts = debts.get(row.debtId());
            if (facts == null
                    || facts.debt().isArchived()
                    || !facts.debt().currency().equals(currency)) {
                continue;
            }
            builder.add(
                    row.month(),
                    ladderIds.contains(row.debtId()) ? row.debtId() : null,
                    counted(row, currency));
        }
        return builder.build();
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "PlannedExtraBook[rows=" + rows.size() + "]";
    }
}
