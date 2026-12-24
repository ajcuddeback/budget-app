package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Builds {@link PlannedExtraView}s from a {@link PlannedExtraBook}. One reading, three screens. */
final class PlannedExtraViews {

    static final String ARCHIVED = "archived";
    static final String PAID_OFF = "paid-off";
    static final String NO_RUNG = "no-rung";

    private PlannedExtraViews() {}

    /** A past month's row reads the current month's target: its money moved when it was paid. */
    private static YearMonth poolMonth(PlannedExtraBook book, YearMonth month) {
        return month.isBefore(book.current()) ? book.current() : month;
    }

    /**
     * Every row of the book whose debt is in {@code debts}, oldest month first.
     *
     * @param debts the debts a row may name, by id. A row for a debt not in it is left out
     * @param base the household's base currency, which Let the plan decide is in
     * @param pool where Let the plan decide pays in a month (#134, #146): the first rung that takes
     *     roll-over and still owes after the plan's own payments, or null from the function when
     *     none owes at the month's start
     * @param spent per currency and month, what the selected projection spent of planned extras, or
     *     null when no projection was made: {@code notNeeded} is then null
     * @param fromCurrent whether to leave out the months before the current one
     */
    static List<PlannedExtraView> of(
            PlannedExtraBook book,
            Currency base,
            Map<UUID, DebtFacts> debts,
            Function<YearMonth, PlannedExtraView.Target> pool,
            Map<Currency, Map<YearMonth, Money>> spent,
            boolean fromCurrent) {
        PlannedExtraView.Target none = new PlannedExtraView.Target(null, null, NO_RUNG);
        Map<Currency, Map<YearMonth, Money>> left = new HashMap<>();
        if (spent != null) {
            for (Map.Entry<Currency, Map<YearMonth, Money>> entry : spent.entrySet()) {
                left.put(entry.getKey(), new HashMap<>(entry.getValue()));
            }
        }
        List<PlannedExtraView> views = new ArrayList<>(book.rows().size());
        for (PlannedExtraBook.Row row : book.rows()) {
            if (fromCurrent && row.month().isBefore(book.current())) {
                continue;
            }
            Currency currency;
            String debtName = null;
            PlannedExtraView.Target target;
            boolean spendable;
            Money counted;
            if (row.debtId() == null) {
                currency = base;
                PlannedExtraView.Target monthly = pool.apply(poolMonth(book, row.month()));
                target = monthly == null ? none : monthly;
                spendable = monthly != null;
            } else {
                DebtFacts facts = debts.get(row.debtId());
                if (facts == null) {
                    continue;
                }
                currency = facts.debt().currency();
                debtName = facts.debt().name();
                String reason =
                        facts.debt().isArchived()
                                ? ARCHIVED
                                : facts.isInThePlan() ? null : PAID_OFF;
                target = new PlannedExtraView.Target(facts.id(), debtName, reason);
                spendable =
                        !ARCHIVED.equals(reason)
                                && !(PAID_OFF.equals(reason)
                                        && pool.apply(poolMonth(book, row.month())) == null);
            }
            counted = spendable ? book.counted(row, currency) : Money.zero(currency);
            Money budgeted =
                    spendable && !row.month().isBefore(book.current())
                            ? Money.of(row.amount(), currency)
                            : Money.zero(currency);
            Boolean notNeeded = null;
            Map<YearMonth, Money> months = left.get(currency);
            if (spent != null && months != null && !row.month().isBefore(book.current())) {
                if (counted.isPositive()) {
                    // Rows of a month share what the projection spent of it, in the order they
                    // were added: the first takes what it can, and a row left with nothing is the
                    // one the plan does not need.
                    Money available = months.getOrDefault(row.month(), Money.zero(currency));
                    Money taken = available.compareTo(counted) < 0 ? available : counted;
                    months.put(row.month(), available.minus(taken));
                    notNeeded = !taken.isPositive();
                } else {
                    notNeeded = true;
                }
            }
            views.add(
                    new PlannedExtraView(
                            row.id(),
                            row.debtId(),
                            debtName,
                            row.month(),
                            Money.of(row.amount(), currency),
                            row.note(),
                            Money.of(row.paid(), currency),
                            book.remaining(row, currency),
                            counted,
                            budgeted,
                            target,
                            notNeeded,
                            row.version()));
        }
        return List.copyOf(views);
    }
}
