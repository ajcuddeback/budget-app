package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * What the plan saves against <b>each debt at its own minimum</b>: every debt paid its minimum
 * monthly, on its own, nothing rolling anywhere (docs/features/debt-plan.md, Interest saved, and
 * the two baselines). Per debt, per type group and per plan; an estimate on the monthly-interest
 * rule.
 *
 * <p>{@code saved = baselineInterest − planInterest}, both reported so a screen can show the
 * subtraction without doing it. {@code monthsSooner} is the months from the plan's payoff month to
 * the baseline's.
 *
 * <p><b>A debt with no rate has no saving.</b> A rate that was neither entered nor derivable is
 * ranked as 0% (DebtFacts#aprDerivable), and at 0% both sides charge no interest, so the saving
 * would read as a confident $0. It is {@code rate-unknown} with every figure null instead, and a
 * group or plan total leaves it out and counts it in {@code excludedNoRate}, so the screen can say
 * <em>"excludes 1 debt with no rate"</em>.
 *
 * @param reason null, or {@code baseline-never-clears} where a minimum alone never clears a debt,
 *     {@code never-clears} where the plan does not, or {@code rate-unknown} where the debt (or, for
 *     a total, every debt in it) has no rate; every figure is then null
 * @param excludedNoRate in a total, how many debts were left out for having no rate; 0 for one debt
 */
public record InterestSaved(
        Money baselineInterest,
        Money planInterest,
        Money saved,
        YearMonth baselinePayoffMonth,
        YearMonth planPayoffMonth,
        Integer monthsSooner,
        String reason,
        int excludedNoRate) {

    public static final String BASELINE_NEVER_CLEARS = "baseline-never-clears";
    public static final String RATE_UNKNOWN = "rate-unknown";

    /** One debt: its own projection at its minimum against its rung's rows in the plan. */
    public static InterestSaved of(
            Projection baseline, Money planInterest, YearMonth planPayoffMonth) {
        if (!(baseline instanceof Projection.Cleared cleared)) {
            return unavailable(BASELINE_NEVER_CLEARS, 0);
        }
        if (planPayoffMonth == null) {
            return unavailable(Projection.Reason.NEVER_CLEARS.code(), 0);
        }
        return between(
                cleared.totalInterest(), cleared.payoffMonth(), planInterest, planPayoffMonth, 0);
    }

    /** One debt whose rate is not known: no figure, rather than a saving worked out at 0%. */
    public static InterestSaved rateUnknown() {
        return unavailable(RATE_UNKNOWN, 0);
    }

    /**
     * Several debts: the interest summed, the months the latest of each. A debt with no rate is
     * left out and counted; any other part without a saving makes the total unavailable.
     */
    public static InterestSaved total(List<InterestSaved> parts, Currency currency) {
        int excluded = 0;
        for (InterestSaved part : parts) {
            if (RATE_UNKNOWN.equals(part.reason())) {
                excluded++;
            }
        }
        Money baseline = Money.zero(currency);
        Money plan = Money.zero(currency);
        YearMonth baselineMonth = null;
        YearMonth planMonth = null;
        int included = 0;
        for (InterestSaved part : parts) {
            if (RATE_UNKNOWN.equals(part.reason())) {
                continue;
            }
            if (part.reason() != null) {
                return unavailable(part.reason(), excluded);
            }
            included++;
            baseline = baseline.plus(part.baselineInterest());
            plan = plan.plus(part.planInterest());
            baselineMonth = later(baselineMonth, part.baselinePayoffMonth());
            planMonth = later(planMonth, part.planPayoffMonth());
        }
        if (included == 0) {
            return unavailable(
                    excluded > 0 ? RATE_UNKNOWN : Projection.Reason.NEVER_CLEARS.code(), excluded);
        }
        return between(baseline, baselineMonth, plan, planMonth, excluded);
    }

    private static InterestSaved between(
            Money baseline,
            YearMonth baselineMonth,
            Money plan,
            YearMonth planMonth,
            int excludedNoRate) {
        return new InterestSaved(
                baseline,
                plan,
                baseline.minus(plan),
                baselineMonth,
                planMonth,
                Math.toIntExact(ChronoUnit.MONTHS.between(planMonth, baselineMonth)),
                null,
                excludedNoRate);
    }

    private static InterestSaved unavailable(String reason, int excludedNoRate) {
        return new InterestSaved(
                null, null, null, null, null, null, Objects.requireNonNull(reason), excludedNoRate);
    }

    private static YearMonth later(YearMonth a, YearMonth b) {
        return a == null || b.isAfter(a) ? b : a;
    }

    /**
     * Interest paid before the start of each month from {@code from}, and the total after the last:
     * the cumulative line of the before-and-after chart. Several row sets are summed by calendar
     * month, so a debt whose own projection starts at a later payment month adds nothing before it;
     * one that has cleared adds nothing more.
     */
    public static List<Money> cumulativeInterest(
            YearMonth from, List<List<ProjectionMonth>> rowSets, Currency currency) {
        int months = span(from, rowSets);
        List<Money> line = new ArrayList<>(months + 1);
        Money sum = Money.zero(currency);
        line.add(sum);
        for (int index = 0; index < months; index++) {
            YearMonth month = from.plusMonths(index);
            for (List<ProjectionMonth> rows : rowSets) {
                ProjectionMonth row = rowIn(rows, month);
                if (row != null) {
                    sum = sum.plus(row.interest());
                }
            }
            line.add(sum);
        }
        return line;
    }

    /**
     * What is owed at the start of each month from {@code from} across the row sets, and zero after
     * the last. A row set that starts later is owed its opening balance until it starts.
     */
    public static List<Money> openings(
            YearMonth from, List<List<ProjectionMonth>> rowSets, Currency currency) {
        int months = span(from, rowSets);
        List<Money> line = new ArrayList<>(months + 1);
        for (int index = 0; index <= months; index++) {
            YearMonth month = from.plusMonths(index);
            Money owed = Money.zero(currency);
            for (List<ProjectionMonth> rows : rowSets) {
                if (rows.isEmpty()) {
                    continue;
                }
                if (month.isBefore(rows.get(0).month())) {
                    owed = owed.plus(rows.get(0).balance());
                    continue;
                }
                ProjectionMonth row = rowIn(rows, month);
                if (row != null) {
                    owed = owed.plus(row.balance());
                }
            }
            line.add(owed);
        }
        return line;
    }

    /** Months from {@code from} to the last row of any set, inclusive. */
    private static int span(YearMonth from, List<List<ProjectionMonth>> rowSets) {
        int months = 0;
        for (List<ProjectionMonth> rows : rowSets) {
            if (!rows.isEmpty()) {
                YearMonth last = rows.get(rows.size() - 1).month();
                months = Math.max(months, Math.toIntExact(from.until(last, ChronoUnit.MONTHS)) + 1);
            }
        }
        return months;
    }

    /** The row for a calendar month; a projection's rows are consecutive months. */
    private static ProjectionMonth rowIn(List<ProjectionMonth> rows, YearMonth month) {
        if (rows.isEmpty()) {
            return null;
        }
        long index = rows.get(0).month().until(month, ChronoUnit.MONTHS);
        return index >= 0 && index < rows.size() ? rows.get((int) index) : null;
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "InterestSaved[monthsSooner="
                + monthsSooner
                + ", reason="
                + reason
                + ", excludedNoRate="
                + excludedNoRate
                + "]";
    }
}
