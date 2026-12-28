package com.budgetowl.logs.service;

import com.budgetowl.common.AuditLog;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.stereotype.Component;

/**
 * The only code that changes a logger's level at run time (docs/features/logs.md rule 5).
 *
 * <p><b>Budget Owl's own packages only.</b> A name outside {@code com.budgetowl}, or one on {@link
 * #DENIED}, is refused before {@link LoggingSystem} sees it, whatever asked. Raising Apache
 * HttpClient prints the {@code Authorization} header and a SimpleFIN claim's response (the access
 * URL); Hibernate's SQL loggers print bind parameters; Spring Security's filter debug and Tomcat's
 * plumbing print cookies and session ids. None of that is reachable from the admin page.
 *
 * <p>The list is hard-coded on purpose: a setting that could shorten it would be the one setting an
 * attacker with the administrator's session wanted.
 */
@Component
public class LogLevelControl {

    /** Never raised from here, even if a {@link LevelScope} were edited to name one. */
    static final List<String> DENIED =
            List.of(
                    "org.apache.hc",
                    "org.apache.http",
                    "org.hibernate",
                    "org.springframework.security",
                    "org.springframework.web",
                    "org.springframework.jdbc",
                    "org.apache.coyote",
                    "org.apache.tomcat",
                    "org.apache.catalina",
                    "org.postgresql",
                    "com.zaxxer",
                    "org.flywaydb",
                    "jdk.event.security",
                    "sun.net.www.protocol.http",
                    "jdk.internal.httpclient",
                    // The audit trail: the person it records never sets what it keeps.
                    AuditLog.NAME,
                    LoggingSystem.ROOT_LOGGER_NAME);

    private final LoggingSystem logging;

    /** Each logger's level as configured at start-up, which a reset goes back to. */
    private final Map<String, LogLevel> configured = new HashMap<>();

    public LogLevelControl(LoggingSystem logging) {
        this.logging = logging;
        for (LevelScope scope : LevelScope.values()) {
            for (String logger : scope.loggers()) {
                LoggerConfiguration current = logging.getLoggerConfiguration(logger);
                configured.put(logger, current == null ? null : current.getConfiguredLevel());
            }
        }
    }

    /** Whether a logger may be changed from the admin page at all. */
    static boolean allowed(String loggerName) {
        if (loggerName == null || !LevelScope.isBudgetOwl(loggerName)) {
            return false;
        }
        for (String denied : DENIED) {
            if (loggerName.equals(denied) || loggerName.startsWith(denied + ".")) {
                return false;
            }
        }
        return true;
    }

    /**
     * Sets every scope to its level: the stored ones as given, the rest back to start-up. Applied
     * {@link LevelScope#APP} first, so an area's own level then wins for its packages.
     *
     * <p><b>Never quieter than Info.</b> Only Debug and Trace are applied; anything else puts the
     * scope back to start-up, whatever asked. The API refuses Warn and Error and the database
     * cannot store them (V98); this is the last of the three, so no row and no caller can silence
     * what a scope logs at Info.
     */
    public void apply(Map<LevelScope, Severity> levels) {
        Map<LevelScope, Severity> ordered = new EnumMap<>(LevelScope.class);
        ordered.putAll(levels);
        for (LevelScope scope : LevelScope.values()) {
            Severity level = ordered.get(scope);
            for (String logger : scope.loggers()) {
                set(
                        logger,
                        level == null || !level.expires()
                                ? configured.get(logger)
                                : toSpring(level));
            }
        }
    }

    /** The level a scope's first logger runs at now, as the page shows it. */
    public Severity effective(LevelScope scope) {
        LoggerConfiguration current = logging.getLoggerConfiguration(scope.loggers().getFirst());
        if (current == null || current.getEffectiveLevel() == null) {
            return Severity.INFO;
        }
        return switch (current.getEffectiveLevel()) {
            case TRACE -> Severity.TRACE;
            case DEBUG -> Severity.DEBUG;
            case WARN -> Severity.WARN;
            case ERROR, FATAL, OFF -> Severity.ERROR;
            default -> Severity.INFO;
        };
    }

    /**
     * @throws IllegalArgumentException for a logger {@link #allowed} refuses — a bug in a scope,
     *     never a request, since no request names a logger
     */
    void set(String loggerName, LogLevel level) {
        if (!allowed(loggerName)) {
            throw new IllegalArgumentException("not a logger the admin page may change");
        }
        logging.setLogLevel(loggerName, level);
    }

    /** Debug or Trace; {@link #apply} never asks for a quieter one. */
    private static LogLevel toSpring(Severity level) {
        return level == Severity.TRACE ? LogLevel.TRACE : LogLevel.DEBUG;
    }
}
