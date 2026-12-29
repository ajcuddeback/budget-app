package com.budgetowl.logs.domain;

import java.util.List;

/**
 * The part of the server a stored log row came from, worked out from its logger name when it is
 * written (docs/features/logs.md rule 4). Raw logger names are not the interface; these are.
 *
 * <p>{@link #OTHER} and {@link #FRAMEWORK} are filters only: levels are set per {@link LevelScope}.
 */
public enum LogArea {
    BANK_SYNC(LevelScope.BANK_SYNC),
    IMPORTS(LevelScope.IMPORTS),
    AUTH(LevelScope.AUTH),
    DEBT(LevelScope.DEBT),
    PLANNER(LevelScope.PLANNER),
    WEB_REQUESTS(LevelScope.WEB_REQUESTS),
    /** Any other Nightjar Budget logger. */
    OTHER(null),
    /** Everything that is not Nightjar's: Spring, the connection pool, Flyway. */
    FRAMEWORK(null);

    private final LevelScope scope;

    LogArea(LevelScope scope) {
        this.scope = scope;
    }

    /**
     * The area a logger belongs to: the named area whose packages hold it, else other or framework.
     */
    public static LogArea of(String loggerName) {
        if (loggerName == null || !LevelScope.isBudgetOwl(loggerName)) {
            return FRAMEWORK;
        }
        for (LogArea area : values()) {
            if (area.scope != null && area.scope.covers(loggerName)) {
                return area;
            }
        }
        return OTHER;
    }

    /** The packages of a named area; none for {@link #OTHER} and {@link #FRAMEWORK}. */
    public List<String> loggers() {
        return scope == null ? List.of() : scope.loggers();
    }
}
