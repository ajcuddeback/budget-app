package com.budgetowl.planner.service;

/** What a scenario change comes to when the scenario is read (ADR-0061). */
public enum ChangeStatus {
    /** The target is there and unchanged since the change was made. Applied. */
    APPLIES,
    /** The real item changed since. Still applied: the scenario's values win for what it set. */
    TARGET_CHANGED,
    /** The real item is gone. Skipped and shown, never a failure. */
    TARGET_GONE,
    /** The payload no longer binds (a rollback to an older release). Skipped and shown. */
    UNREADABLE
}
