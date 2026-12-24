package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Where <b>Let the plan decide</b> pays in each month (#134): read off the plan's own projection of
 * the base-currency ladder, so it is the rung the ladder really spends the pool row on that month.
 *
 * <p>The first rung, in rank order, that takes roll-over and still owes at the start of the month
 * (its opening balance there is above zero). For the current month that is today's top rung; once
 * it clears, the next rung is the target, and in a month after everything has cleared there is
 * none.
 */
final class PoolTargets {

    /** A ladder with no rung: no month has a target. */
    static final PoolTargets NONE = new PoolTargets(List.of());

    private final List<Rung> rungs;
    private final Map<YearMonth, PlannedExtraView.Target> memo = new HashMap<>();
    private final Map<YearMonth, PlannedExtraView.Target> landing = new HashMap<>();

    private PoolTargets(List<Rung> rungs) {
        this.rungs = rungs;
    }

    /** What one rung of the projection says: who it is and what it owed month by month. */
    record Rung(UUID id, String name, boolean takesRollOver, List<ProjectionMonth> months) {}

    static PoolTargets of(PayoffProjection.Ranked ranked) {
        return new PoolTargets(
                ranked.rungs().stream()
                        .map(
                                rung ->
                                        new Rung(
                                                rung.debt().id(),
                                                rung.debt().name(),
                                                rung.debt().takesRollOver(),
                                                rung.months()))
                        .toList());
    }

    /** The target in {@code month}, or null when no rung that takes roll-over still owes then. */
    PlannedExtraView.Target at(YearMonth month) {
        if (memo.containsKey(month)) {
            return memo.get(month);
        }
        PlannedExtraView.Target found = null;
        for (Rung rung : rungs) {
            if (rung.takesRollOver() && owesAtStart(rung.months(), month)) {
                found = new PlannedExtraView.Target(rung.id(), rung.name(), null);
                break;
            }
        }
        memo.put(month, found);
        return found;
    }

    /**
     * Where a SAVED Let-the-plan-decide extra's money lands in {@code month} (#146): the first
     * rung, in the ladder's order, that takes roll-over and still owes after the plan's own
     * payments that month, read off this projection. The dialog names a new extra's rung the same
     * way ({@link #firstStillOwing}), so in the month a rung clears on the plan's payments alone,
     * the list and the dialog both name the next one, where the money rolls.
     *
     * <p>A row's {@code plannedExtra} is what planned extras added to its payment, from the same
     * opening balance, so its closing balance plus that is what it owed after the plan's own
     * payments. When no rung still owes then (the plan clears the last one that month), this is
     * {@link #at}: null exactly when {@code at} is, so whether the row counts does not change.
     *
     * @return the target, or null when no rung that takes roll-over owes at the start of the month
     */
    PlannedExtraView.Target landsIn(YearMonth month) {
        if (landing.containsKey(month)) {
            return landing.get(month);
        }
        PlannedExtraView.Target found = null;
        for (Rung rung : rungs) {
            if (rung.takesRollOver() && owesAfterPlan(rung.months(), month)) {
                found = new PlannedExtraView.Target(rung.id(), rung.name(), null);
                break;
            }
        }
        if (found == null) {
            found = at(month);
        }
        landing.put(month, found);
        return found;
    }

    /**
     * Where a NEW Let-the-plan-decide extra in a month would go: the first rung, in the ladder's
     * order, that takes roll-over and still owes after the plan's own payments that month (owner,
     * 0.6.11). Pool money cascades down the ladder, so in the month a rung clears on the plan's
     * payments alone, the extra goes to the next one, and the limit must name and cap that one.
     *
     * @param owedAfterPlan what each debt still owes in the month after the plan's payments
     * @return the target, or null when no rung that takes roll-over still owes then
     */
    PlannedExtraView.Target firstStillOwing(Map<UUID, Money> owedAfterPlan) {
        for (Rung rung : rungs) {
            Money owed = owedAfterPlan.get(rung.id());
            if (rung.takesRollOver() && owed != null && owed.isPositive()) {
                return new PlannedExtraView.Target(rung.id(), rung.name(), null);
            }
        }
        return null;
    }

    /**
     * Whether the rung still owes in {@code month} after the plan's own payments, before planned
     * extras. Past its last row, as {@link #owesAtStart}.
     */
    private static boolean owesAfterPlan(List<ProjectionMonth> rows, YearMonth month) {
        for (ProjectionMonth row : rows) {
            if (row.month().equals(month)) {
                return row.balanceAfter().plus(row.plannedExtra()).isPositive();
            }
        }
        return owesAtStart(rows, month);
    }

    /**
     * Whether the rung's opening balance in {@code month} is above zero. A month with no row is one
     * the rung has cleared before; past its last row it still owes only when the plan stopped at
     * its cap with a balance left.
     */
    private static boolean owesAtStart(List<ProjectionMonth> rows, YearMonth month) {
        ProjectionMonth last = null;
        for (ProjectionMonth row : rows) {
            if (row.month().equals(month)) {
                return row.balance().isPositive();
            }
            last = row;
        }
        if (last == null || !month.isAfter(last.month())) {
            return false;
        }
        Money after = last.balanceAfter();
        return after.isPositive();
    }
}
