package com.budgetowl.logs.domain;

/**
 * What an {@code admin_audit_events} row records (V99, docs/features/logs.md rule 10). On the wire
 * as its name. A new action is a code change and a migration (the CHECK on {@code action}).
 */
public enum AdminAuditAction {
    /** A level was raised, or put back to normal. */
    LOG_LEVEL_CHANGED,
    /** How many days the log is kept. */
    LOG_RETENTION_CHANGED,
    /** The log was downloaded, as a text or a JSON file. */
    LOGS_DOWNLOADED
}
