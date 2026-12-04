package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.PayoffPlan;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;

/**
 * What the month's debt figures read from the household's payoff plan, as a value (ADR-0061).
 *
 * <p>A record rather than the {@link PayoffPlan} entity, so the planner's overlay can state a plan
 * with another extra without building or holding an entity at all.
 *
 * @param strategy {@code AVALANCHE}, {@code SNOWBALL} or {@code CUSTOM}
 * @param extraAmount what the plan puts towards debt beyond the minimums
 * @param freedSince a debt cleared before this frees nothing into the plan
 */
public record PlanRow(String strategy, BigDecimal extraAmount, Instant freedSince, long version) {

    public PlanRow {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(extraAmount, "extraAmount");
        Objects.requireNonNull(freedSince, "freedSince");
    }

    public static PlanRow of(PayoffPlan plan) {
        return new PlanRow(
                plan.strategy(), plan.extraAmountValue(), plan.freedSince(), plan.version());
    }

    public Money extraAmount(Currency currency) {
        return Money.of(extraAmount, currency);
    }

    /** The same plan with another extra. */
    public PlanRow withExtra(BigDecimal extra) {
        return new PlanRow(strategy, extra, freedSince, version);
    }

    /** Redacted: the extra is a statement of what the household can spare. */
    @Override
    public String toString() {
        return "PlanRow[strategy=" + strategy + ", version=" + version + "]";
    }
}
