package com.budgetowl.debt.service;

import java.util.List;
import java.util.UUID;

/**
 * A change to the household's plan.
 *
 * <p><b>Setting a strategy is a write</b>, even though it stores two values and computes nothing: a
 * {@code VIEWER} is refused here as everywhere, because the figures the household acts on would
 * change.
 *
 * @param strategy the order to attack in, or null to leave it alone
 * @param monthlyAmount a total, minimums included, as a decimal string (ADR-0006), from a client
 *     that predates {@code extraAmount}: stored as the extra above today's minimums, and as no
 *     extra at or below them. Null to leave the extra alone
 * @param extraAmount what to put on top of the minimums each month, or null to leave it alone. At
 *     most one of the two
 * @param customOrder the household's own order, as debt ids from rung 1 down, or null to leave
 *     every debt's position alone. A debt the list leaves out has its position <b>cleared</b>, so
 *     the list is the whole order rather than a patch to it — a half-applied order is how two
 *     members' drags end up interleaved
 * @param version the plan's version, required: optimistic locking only works if the caller says
 *     which version it read
 */
public record PlanChanges(
        String strategy,
        String monthlyAmount,
        String extraAmount,
        List<UUID> customOrder,
        long version) {

    public PlanChanges {
        customOrder = customOrder == null ? null : List.copyOf(customOrder);
    }

    /** Redacted: the amounts are a statement of disposable income. */
    @Override
    public String toString() {
        return "PlanChanges[strategy=" + strategy + ", version=" + version + "]";
    }
}
