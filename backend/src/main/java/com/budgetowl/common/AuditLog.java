package com.budgetowl.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The audit trail's own logger, {@value #NAME} (ADR-0090, docs/features/logs.md rule 10).
 *
 * <p>Security-relevant events are written here rather than to the class that did them: a sign-in
 * that succeeded or failed, a phone token issued, a device signed out, a log level or the log
 * retention changed, the log downloaded. That puts them out of reach of the levels Admin → Logs
 * sets, so the person they record cannot quieten them:
 *
 * <ul>
 *   <li>{@code application.yml} pins {@value #NAME} at {@code INFO}. A level set on {@code
 *       com.budgetowl} does not reach a logger with a level of its own.
 *   <li>No {@code LevelScope} covers it, and {@code LogLevelControl} refuses it by name.
 *   <li>The stored copy never evicts its rows for the row cap, only for the retention.
 * </ul>
 *
 * <p>What goes here follows security-model.md like any line: ids, kinds, counts and the source IP,
 * never a value.
 */
public final class AuditLog {

    /** The logger's name. Outside every package a level is set for. */
    public static final String NAME = "com.budgetowl.audit";

    /** The audit trail. */
    public static final Logger LOG = LoggerFactory.getLogger(NAME);

    private AuditLog() {}

    /** Whether {@code loggerName} is the audit trail. */
    public static boolean isAudit(String loggerName) {
        return NAME.equals(loggerName);
    }
}
