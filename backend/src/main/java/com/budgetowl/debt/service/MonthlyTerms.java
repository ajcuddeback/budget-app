package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtTermsRow;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * What a debt's arithmetic uses in each month: its rate, its minimum, and what it pays on its own
 * (ADR-0056). Month <em>m</em> reads the row in force in <em>m</em>, so a change scheduled for next
 * January starts in January's projected month and leaves every earlier month as it was.
 *
 * <p>Every consumer that loops over months — the estimate that rolls a balance forward, a single
 * debt's projection, the payoff ladder, the histories — asks this, with the month it is in, rather
 * than holding one rate and one minimum for the whole loop. With no row after the first, every
 * month answers the same and the loop is arithmetically what it was before terms were dated.
 *
 * <p>Resolved lazily and once per row: a solved rate is the one expensive step, and a history
 * reading years of days would otherwise repeat it. Not thread-safe: built and read within one
 * request.
 */
public final class MonthlyTerms {

    /**
     * What one row resolves to.
     *
     * @param rate the rate the arithmetic uses, entered or solved
     * @param minimum the monthly minimum
     * @param own what the debt pays on its own each month (ADR-0047)
     * @param payment the payment the household entered, or null when none was
     */
    record Resolved(DebtBalanceService.Rate rate, Money minimum, OwnPayments own, Money payment) {

        Resolved {
            Objects.requireNonNull(rate, "rate");
            Objects.requireNonNull(minimum, "minimum");
            Objects.requireNonNull(own, "own");
        }
    }

    /** The rows by start, undated first; {@code starts[i]} is row i's start as epoch months. */
    private final DebtTermsRow[] rows;

    private final int[] starts;
    private final Resolved[] resolved;
    private final Function<DebtTermsRow, Resolved> resolver;
    private final Resolved fixed;

    private MonthlyTerms(
            List<DebtTermsRow> sorted, Function<DebtTermsRow, Resolved> resolver, Resolved fixed) {
        this.rows = sorted.toArray(new DebtTermsRow[0]);
        this.starts = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            starts[i] = rows[i].effectiveMonth().map(MonthlyTerms::epoch).orElse(Integer.MIN_VALUE);
        }
        this.resolved = new Resolved[rows.length];
        this.resolver = resolver;
        this.fixed = fixed;
    }

    /** Months since year 0: what rows are searched by, with no object made per lookup. */
    private static int epoch(YearMonth month) {
        return month.getYear() * 12 + month.getMonthValue() - 1;
    }

    /** Terms that are the same in every month. */
    static MonthlyTerms constant(
            DebtBalanceService.Rate rate, Money minimum, OwnPayments own, Money payment) {
        return new MonthlyTerms(List.of(), null, new Resolved(rate, minimum, own, payment));
    }

    /** Terms that change from the months of {@code rows}, resolved as each is first asked for. */
    static MonthlyTerms dated(List<DebtTermsRow> rows, Function<DebtTermsRow, Resolved> resolver) {
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("a debt has terms");
        }
        List<DebtTermsRow> sorted = new java.util.ArrayList<>(rows);
        sorted.sort(
                java.util.Comparator.comparingInt(
                        row ->
                                row.effectiveMonth()
                                        .map(MonthlyTerms::epoch)
                                        .orElse(Integer.MIN_VALUE)));
        return new MonthlyTerms(sorted, Objects.requireNonNull(resolver), null);
    }

    /**
     * The same terms in every month, from a rate and a minimum alone: for a ladder with no bill.
     */
    public static MonthlyTerms constant(BigDecimal apr, Money minimum) {
        return constant(
                new DebtBalanceService.Rate(apr, TermSource.ENTERED, true),
                minimum,
                OwnPayments.minimumOnly(minimum),
                null);
    }

    /** The rate in {@code month}, never negative. */
    public BigDecimal aprIn(YearMonth month) {
        return in(month).rate().apr();
    }

    DebtBalanceService.Rate rateIn(YearMonth month) {
        return in(month).rate();
    }

    /** The monthly minimum in {@code month}. */
    public Money minimumIn(YearMonth month) {
        return in(month).minimum();
    }

    /** The payment the household entered in {@code month}'s terms, if one was. */
    public java.util.Optional<Money> paymentIn(YearMonth month) {
        return java.util.Optional.ofNullable(in(month).payment());
    }

    /** What the debt pays on its own in {@code month}: see {@link OwnPayments}. */
    public OwnPayments ownIn(YearMonth month) {
        return in(month).own();
    }

    /** Whether any month after {@code month} reads different terms from it. */
    public boolean changesAfter(YearMonth month) {
        return fixed == null && firstStartAfter(epoch(month)) < rows.length;
    }

    /**
     * Whether a different row starts in one of the {@code months} after {@code month}: the window a
     * projection covers. A row beyond it changes nothing the projection computes.
     */
    public boolean changesWithin(YearMonth month, int months) {
        if (fixed != null) {
            return false;
        }
        int at = firstStartAfter(epoch(month));
        return at < rows.length && starts[at] <= epoch(month) + months;
    }

    /** The first month after {@code month} a different row starts in, if there is one. */
    public java.util.Optional<YearMonth> nextChangeAfter(YearMonth month) {
        if (fixed != null) {
            return java.util.Optional.empty();
        }
        int at = firstStartAfter(epoch(month));
        return at < rows.length ? rows[at].effectiveMonth() : java.util.Optional.empty();
    }

    /** The index of the first row starting after {@code epochMonth}, or the row count. */
    private int firstStartAfter(int epochMonth) {
        int low = 0;
        int high = starts.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (starts[middle] > epochMonth) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    private Resolved in(YearMonth month) {
        if (fixed != null) {
            return fixed;
        }
        // The last row that starts on or before the month; the first row always does.
        int index = Math.max(0, firstStartAfter(epoch(month)) - 1);
        Resolved found = resolved[index];
        if (found == null) {
            found = resolver.apply(rows[index]);
            resolved[index] = found;
        }
        return found;
    }

    @Override
    public String toString() {
        return "MonthlyTerms[rows=" + rows.length + "]";
    }
}
