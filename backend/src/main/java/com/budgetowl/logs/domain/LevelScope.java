package com.budgetowl.logs.domain;

import com.budgetowl.common.AuditLog;
import java.util.List;

/**
 * What a level can be set for: the app overall, or one named area (docs/features/logs.md rule 5).
 *
 * <p>Each maps to <b>Nightjar Budget packages only</b>. Nothing here names a third-party logger,
 * and {@code LogLevelControl} refuses one even if a later edit added it: raising Apache HttpClient,
 * Hibernate or Spring Security would print credentials (ADR-0090).
 *
 * <p><b>The audit trail is in none of them</b>, {@code APP} included: {@link AuditLog#NAME} has a
 * level of its own, pinned at Info, so the person it records cannot change what it keeps.
 */
public enum LevelScope {
    APP(List.of(LevelScope.ROOT_PACKAGE)),
    BANK_SYNC(List.of("com.budgetowl.bank", "com.budgetowl.bankmatch", "com.budgetowl.bankpair")),
    IMPORTS(List.of("com.budgetowl.imports")),
    AUTH(List.of("com.budgetowl.auth", "com.budgetowl.household")),
    DEBT(List.of("com.budgetowl.debt")),
    PLANNER(List.of("com.budgetowl.planner")),
    WEB_REQUESTS(List.of("com.budgetowl.common.web"));

    /** The one package every level this app sets lives under. */
    public static final String ROOT_PACKAGE = "com.budgetowl";

    private final List<String> loggers;

    LevelScope(List<String> loggers) {
        this.loggers = List.copyOf(loggers);
    }

    public List<String> loggers() {
        return loggers;
    }

    /** Whether {@code loggerName} is this scope's package or inside it. Never the audit trail. */
    boolean covers(String loggerName) {
        if (AuditLog.isAudit(loggerName)) {
            return false;
        }
        for (String logger : loggers) {
            if (loggerName.equals(logger) || loggerName.startsWith(logger + ".")) {
                return true;
            }
        }
        return false;
    }

    /** {@code com.budgetowl} or a logger inside it, and not {@code com.budgetowlx}. */
    public static boolean isBudgetOwl(String loggerName) {
        return loggerName.equals(ROOT_PACKAGE) || loggerName.startsWith(ROOT_PACKAGE + ".");
    }
}
