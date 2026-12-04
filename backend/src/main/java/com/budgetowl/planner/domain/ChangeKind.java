package com.budgetowl.planner.domain;

/** What a change does to its target. */
public enum ChangeKind {
    /** The scenario has an item the real plan does not. */
    ADD,
    /** The scenario changes some fields of a real item; the rest follow the real plan. */
    EDIT,
    /** The scenario drops a real item: a bill or income source is retired, an envelope deleted. */
    REMOVE
}
