package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * The payoff plan as a screen reads it: the two figures the household chose, and everything derived
 * from them.
 *
 * <p><b>Grouped by currency</b>, because the plan's totals are per currency (ADR-0022). A household
 * with debts in two currencies gets no single debt-free date and no combined total interest — those
 * would need a rate the instance may not have, and a converted figure is never the input to stored
 * arithmetic. The grouping says so rather than inventing one, the same way the ledger returns a
 * null page total when a page mixes currencies.
 *
 * @param strategy the selection. <b>Both named strategies are projected whichever one is
 *     selected</b> — the comparison card is a product requirement, not a view of the selection
 * @param monthlyAmount what the plan puts towards debt each month in the base currency: {@code
 *     minimums + freedAmount + extraAmount}, worked out on every read
 * @param extraAmount what the household chose to put on top of its minimums
 * @param minimums the sum of every ranked debt's minimum, in the base currency. The plan header's
 *     two terms are this and {@code monthlyAmount}; the designs' own figures do not reconcile, so
 *     the API defines them and the screen does not copy the numbers
 * @param freedAmount the minimums of the base-currency debts the plan has paid off, which stay in
 *     it and roll down (ADR-0046). Zero with no base-currency debt left to pay
 * @param freedFrom the debts {@code freedAmount} is made of, so a screen can name them
 * @param debtCount how many debts are ranked. Zero is the empty state, and the screen says what the
 *     page is for rather than rendering a chart of nothing and a debt-free date of today
 * @param groups one per currency, the household's base currency first
 * @param version the plan's own, for {@code PUT}. Two members changing strategy collide on it
 * @param plannedExtras the planned extras for this month and later, whose debt is still in the plan
 *     or which are for Let the plan decide, each with whether the projection needs it (ADR-0057)
 */
public record PlanView(
        String strategy,
        Money monthlyAmount,
        Money extraAmount,
        Money minimums,
        Money freedAmount,
        List<FreedMinimum> freedFrom,
        int debtCount,
        List<CurrencyGroup> groups,
        long version,
        List<TypeGroup> typeGroups,
        List<PlannedExtraView> plannedExtras) {

    public PlanView {
        freedFrom = List.copyOf(freedFrom);
        groups = List.copyOf(groups);
        typeGroups = List.copyOf(typeGroups);
        plannedExtras = List.copyOf(plannedExtras);
    }

    /**
     * One debt type the household has, in one currency (docs/features/debt-plan.md, Groups by
     * type). A reading of the one ladder: it never changes the order or a payment.
     *
     * @param debtCount the type's debts the plan ranks, or, for a cleared type, its paid-off ones
     * @param debtFreeMonth the latest payoff month of its ranked debts under the selected strategy;
     *     null when one never clears or the type is cleared
     * @param paidOffMonth for a type with nothing left in the plan: when its last debt was paid off
     * @param series the type's own balance-to-zero line, empty for a cleared type
     */
    public record TypeGroup(
            String type,
            String currency,
            int debtCount,
            Money owed,
            YearMonth debtFreeMonth,
            YearMonth paidOffMonth,
            String reason,
            List<SeriesPoint> series,
            int seriesMonthStride,
            InterestSaved interestSaved) {

        public TypeGroup {
            series = List.copyOf(series);
        }

        /** The month the group is sorted by: when it is, or was, cleared. */
        public YearMonth clearedMonth() {
            return debtFreeMonth != null ? debtFreeMonth : paidOffMonth;
        }

        @Override
        public String toString() {
            return "TypeGroup[type=<redacted>, debtFreeMonth=" + debtFreeMonth + "]";
        }
    }

    /** A paid-off debt whose minimum the plan keeps. */
    public record FreedMinimum(UUID debtId, String name, Money minimum) {

        /** Redacted: a name and an amount. */
        @Override
        public String toString() {
            return "FreedMinimum[debtId=" + debtId + "]";
        }
    }

    /** True when the plan spans more than one currency, which is what makes the totals partial. */
    public boolean isMixedCurrency() {
        return groups.size() > 1;
    }

    /**
     * One currency's ladder.
     *
     * @param monthlyAmount what <b>this group's</b> projection assumed: its minimums and the
     *     minimums its paid-off debts freed, plus the plan's extra for the plan's own currency. Any
     *     other currency is projected without the extra, because the extra exists in one currency
     *     and cannot be allocated in another without a rate (ADR-0022). The field is reported so
     *     the assumption is visible rather than mysterious
     * @param surplus what this group's projection allocates beyond its minimums: the freed
     *     minimums, and the plan's extra for its own currency
     * @param belowMinimums always false: minimums are always planned. Reported for a client that
     *     still reads it
     * @param selected the full ladder for the selected strategy: this is where the rungs are
     * @param avalanche and {@code snowball}: the comparison, with <b>no rungs</b>. Both carry their
     *     own series so the chart can draw two lines from one request
     * @param minimumsOnly the selected order at its minimums alone, with no rungs: the chart's
     *     comparison line. Null where the group has no surplus, since it is then the plan itself
     * @param monthsSavedByExtra how much sooner the surplus makes the group debt-free than {@code
     *     minimumsOnly}; null unless both are debt-free within the cap
     * @param interestSavedByExtra how much less interest the extra pays than {@code minimumsOnly};
     *     null exactly when {@code monthsSavedByExtra} is
     */
    public record CurrencyGroup(
            String currency,
            boolean planCurrency,
            Money monthlyAmount,
            Money minimums,
            Money surplus,
            Money owed,
            boolean belowMinimums,
            StrategyProjection selected,
            StrategyProjection avalanche,
            StrategyProjection snowball,
            StrategyProjection minimumsOnly,
            Integer monthsSavedByExtra,
            Money interestSavedByExtra,
            InterestSaved interestSaved,
            BeforeAfter beforeAfter) {

        /**
         * Redacted, like its two siblings in this file.
         *
         * <p>The generated {@code toString} prints every component, and {@code Money.toString}
         * prints the figure — so the default here is five amounts, one of which ({@code owed}) is
         * everything the household owes in this currency. Nothing logs it today; the control is
         * that the next {@code log.debug("plan={}", group)} or interpolated exception message
         * cannot leak one by accident (docs/features/debt-plan.md, controls).
         */
        @Override
        public String toString() {
            return "CurrencyGroup[currency=" + currency + ", planCurrency=" + planCurrency + "]";
        }
    }

    /**
     * One strategy's answer.
     *
     * @param debtFreeMonth the latest of the per-debt payoff months, or null when at least one debt
     *     does not clear within the cap. Null rather than a date that ignores the underwater debt
     * @param firstWinMonth when rung 1 clears. Reported on its own because it is snowball's whole
     *     argument
     * @param reason why a debt has no payoff month, where one has none: {@code never-clears}, for a
     *     ladder where a debt's payment does not cover its interest or nothing is paid at all
     * @param rungs the order and the per-debt allocation. <b>Empty on the two comparison
     *     projections</b>: the table is drawn for the selected strategy, and shipping every rung
     *     three times would carry two copies nothing renders
     * @param series the balance-to-zero line, one point per month, <b>bounded independently of the
     *     solver's 600-month iteration cap</b> (docs/features/debt-plan.md). A number a human reads
     *     off a chart does not need monthly resolution to year 50
     * @param seriesMonthStride how many months one point stands for: 1 for a plan that clears
     *     inside the cap, more for one that runs long. Reported so a client labels the axis
     *     correctly rather than assuming months
     */
    public record StrategyProjection(
            String strategy,
            YearMonth debtFreeMonth,
            YearMonth firstWinMonth,
            Money totalInterest,
            String reason,
            List<Rung> rungs,
            List<SeriesPoint> series,
            int seriesMonthStride,
            PayoffProjection.Returned returned) {

        public StrategyProjection {
            rungs = List.copyOf(rungs);
            series = List.copyOf(series);
        }

        /** Redacted: {@code totalInterest} is an amount, and the series is a balance per month. */
        @Override
        public String toString() {
            return "StrategyProjection[strategy="
                    + strategy
                    + ", debtFreeMonth="
                    + debtFreeMonth
                    + ", reason="
                    + reason
                    + ", rungs="
                    + rungs.size()
                    + ", series="
                    + series.size()
                    + "]";
        }
    }

    /** One debt's place in the ladder, with the allocation the plan makes it in the first month. */
    public record Rung(
            int rung,
            UUID debtId,
            String name,
            String kind,
            String servicer,
            Money balance,
            java.math.BigDecimal apr,
            boolean aprDerivable,
            Money minimum,
            Money extra,
            Money monthlyAmount,
            YearMonth payoffMonth,
            Money totalInterest,
            String type,
            InterestSaved interestSaved,
            boolean noRollOver,
            PayoffProjection.RollOver rollOver) {

        /** Redacted: a rung is a name, a balance and a rate in one line. */
        @Override
        public String toString() {
            return "Rung[rung=" + rung + ", debtId=" + debtId + "]";
        }
    }

    /** One point on the chart: what is still owed at the start of that month. */
    /**
     * Before and after: each debt at its own minimum against the plan, as what is owed at the start
     * of each month and the interest paid by then. Every line starts at the plan's month 1.
     */
    public record BeforeAfter(
            List<SeriesPoint> baselineBalance,
            List<SeriesPoint> planBalance,
            List<SeriesPoint> baselineInterest,
            List<SeriesPoint> planInterest,
            int seriesMonthStride) {

        public BeforeAfter {
            baselineBalance = List.copyOf(baselineBalance);
            planBalance = List.copyOf(planBalance);
            baselineInterest = List.copyOf(baselineInterest);
            planInterest = List.copyOf(planInterest);
        }

        @Override
        public String toString() {
            return "BeforeAfter[stride=" + seriesMonthStride + "]";
        }
    }

    public record SeriesPoint(YearMonth month, Money balance) {

        @Override
        public String toString() {
            return "SeriesPoint[month=" + month + "]";
        }
    }

    /** Redacted: a generated one is the household's whole financial position in a line. */
    @Override
    public String toString() {
        return "PlanView[strategy=" + strategy + ", debtCount=" + debtCount + "]";
    }
}
