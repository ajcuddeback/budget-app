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
 * @param reason null, or {@code baseline-never-clears} where a minimum alone never clears a debt,
 *     or {@code never-clears} where the plan does not; every figure is then null
 */
public record InterestSaved(
        Money baselineInterest,
        Money planInterest,
        Money saved,
        YearMonth baselinePayoffMonth,
        YearMonth planPayoffMonth,
        Integer monthsSooner,
        String reason) {

    public static final String BASELINE_NEVER_CLEARS = "baseline-never-clears";

    /** One debt: its own projection at its minimum against its rung's rows in the plan. */
    public static InterestSaved of(
            Projection baseline, Money planInterest, YearMonth planPayoffMonth) {
        if (!(baseline instanceof Projection.Cleared cleared)) {
            return unavailable(BASELINE_NEVER_CLEARS);
        }
        if (planPayoffMonth == null) {
            return unavailable(Projection.Reason.NEVER_CLEARS.code());
        }
        return between(
                cleared.totalInterest(), cleared.payoffMonth(), planInterest, planPayoffMonth);
    }

    /** Several debts: the interest summed, the months the latest of each. */
    public static InterestSaved total(List<InterestSaved> parts, Currency currency) {
        Money baseline = Money.zero(currency);
        Money plan = Money.zero(currency);
        YearMonth baselineMonth = null;
        YearMonth planMonth = null;
        for (InterestSaved part : parts) {
            if (part.reason() != null) {
                return unavailable(part.reason());
            }
            baseline = baseline.plus(part.baselineInterest());
            plan = plan.plus(part.planInterest());
            baselineMonth = later(baselineMonth, part.baselinePayoffMonth());
            planMonth = later(planMonth, part.planPayoffMonth());
        }
        if (parts.isEmpty()) {
            return unavailable(Projection.Reason.NEVER_CLEARS.code());
        }
        return between(baseline, baselineMonth, plan, planMonth);
    }

    private static InterestSaved between(
            Money baseline, YearMonth baselineMonth, Money plan, YearMonth planMonth) {
        return new InterestSaved(
                baseline,
                plan,
                baseline.minus(plan),
                baselineMonth,
                planMonth,
                Math.toIntExact(ChronoUnit.MONTHS.between(planMonth, baselineMonth)),
                null);
    }

    private static InterestSaved unavailable(String reason) {
        return new InterestSaved(
                null, null, null, null, null, null, Objects.requireNonNull(reason));
    }

    private static YearMonth later(YearMonth a, YearMonth b) {
        return a == null || b.isAfter(a) ? b : a;
    }

    /**
     * Interest paid before the start of each month, and the total after the last: the cumulative
     * line of the before-and-after chart. Several row sets that start in the same month are summed
     * month by month; one that has cleared adds nothing more.
     */
    public static List<Money> cumulativeInterest(
            List<List<ProjectionMonth>> rowSets, Currency currency) {
        int months = longest(rowSets);
        List<Money> line = new ArrayList<>(months + 1);
        Money sum = Money.zero(currency);
        line.add(sum);
        for (int month = 0; month < months; month++) {
            for (List<ProjectionMonth> rows : rowSets) {
                if (month < rows.size()) {
                    sum = sum.plus(rows.get(month).interest());
                }
            }
            line.add(sum);
        }
        return line;
    }

    /** What is owed at the start of each month across the row sets, and zero after the last. */
    public static List<Money> openings(List<List<ProjectionMonth>> rowSets, Currency currency) {
        int months = longest(rowSets);
        List<Money> line = new ArrayList<>(months + 1);
        for (int month = 0; month <= months; month++) {
            Money owed = Money.zero(currency);
            for (List<ProjectionMonth> rows : rowSets) {
                if (month < rows.size()) {
                    owed = owed.plus(rows.get(month).balance());
                }
            }
            line.add(owed);
        }
        return line;
    }

    private static int longest(List<List<ProjectionMonth>> rowSets) {
        int months = 0;
        for (List<ProjectionMonth> rows : rowSets) {
            months = Math.max(months, rows.size());
        }
        return months;
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "InterestSaved[monthsSooner=" + monthsSooner + ", reason=" + reason + "]";
    }
}
