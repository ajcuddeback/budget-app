package com.budgetowl.planner.domain;

/**
 * What a change is about. A closed set: each one is something the real plan can express and a real
 * write method can apply (ADR-0061).
 */
public enum TargetType {
    BILL,
    INCOME,
    /** One envelope of one month. */
    ENVELOPE,
    /** The household's debt plan: its extra. There is one, so it has no target id. */
    DEBT_PLAN,
    /** A goal's monthly set-aside, from a month on (#136). Edit only. */
    GOAL;

    /** Whether the item has an id of its own. */
    public boolean hasId() {
        return this != DEBT_PLAN;
    }
}
