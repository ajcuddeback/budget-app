package com.budgetowl.goal.service;

import java.util.Currency;
import java.util.List;
import java.util.UUID;

/**
 * Everything the month's goals term reads, loaded once (ADR-0061).
 *
 * @param goals every goal of the household, in the order the live query gives
 */
public record GoalInputs(Currency base, List<GoalRow> goals) {

    /**
     * One goal as the term reads it.
     *
     * @param version the goal's version, which the planner's change records and a plan write checks
     * @param ledger its plan and recorded contributions; null for a goal the term does not count
     *     (archived, or in another currency), which is never loaded
     */
    public record GoalRow(
            UUID id,
            String name,
            Currency currency,
            boolean archived,
            long version,
            GoalLedger ledger) {}

    /** The same inputs with other goals: what an overlay builds. */
    public GoalInputs with(List<GoalRow> other) {
        return new GoalInputs(base, List.copyOf(other));
    }

    @Override
    public String toString() {
        return "GoalInputs[goals=" + goals.size() + "]";
    }
}
