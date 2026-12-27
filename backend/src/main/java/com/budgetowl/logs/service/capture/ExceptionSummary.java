package com.budgetowl.logs.service.capture;

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogRedactor;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The part of an exception worth storing (docs/features/logs.md rule 2): each cause's class and
 * message, and up to {@link #MAXIMUM_FRAMES} frames from Budget Owl's own code. Never the whole
 * trace: it is long, it is mostly the framework, and the console log still has it.
 *
 * <p>Each message is redacted before it is cut, and a database exception keeps only its
 * constraint's name: its message can quote the refused row. The writer redacts the whole summary
 * again with the message.
 */
final class ExceptionSummary {

    static final int MAXIMUM_CAUSES = 5;
    static final int MAXIMUM_FRAMES = 12;
    static final int MAXIMUM_MESSAGE = 500;

    /** Built well past the stored cap, so the cap rather than this decides where it ends. */
    static final int MAXIMUM_LENGTH = 6_000;

    /**
     * Exceptions whose message may carry a row's values. Matched by name: the proxy carries the
     * class's name, not the class, and a wrapper such as Spring's is as likely to quote the row.
     */
    private static final List<String> DATABASE_MARKERS =
            List.of(
                    "SQLException",
                    "org.postgresql.",
                    "org.hibernate.exception.",
                    "JDBCException",
                    "DataIntegrityViolation",
                    "DataAccessException",
                    "ConstraintViolation",
                    "DuplicateKey",
                    "BadSqlGrammar",
                    "UncategorizedSQL");

    private static final Pattern CONSTRAINT =
            Pattern.compile("(?i)constraint \"([a-z0-9_]{1,63})\"");

    private ExceptionSummary() {}

    static boolean fromTheDatabase(String className) {
        return className != null && DATABASE_MARKERS.stream().anyMatch(className::contains);
    }

    static Optional<String> constraintOf(String message) {
        Matcher matcher =
                CONSTRAINT.matcher(
                        message.length() > 2_000 ? message.substring(0, 2_000) : message);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }

    static String of(IThrowableProxy thrown) {
        if (thrown == null) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        int frames = 0;
        int depth = 0;
        for (IThrowableProxy cause = thrown;
                cause != null && depth < MAXIMUM_CAUSES && out.length() < MAXIMUM_LENGTH;
                cause = cause.getCause(), depth++) {
            if (depth > 0) {
                out.append("\nCaused by: ");
            }
            out.append(cause.getClassName());
            String message = cause.getMessage();
            if (message != null && !message.isBlank()) {
                if (fromTheDatabase(cause.getClassName())) {
                    // A database message can quote the row it refused: a password, a token, an
                    // amount (gotchas.md). The constraint's name is what a reader needs.
                    constraintOf(message)
                            .ifPresent(name -> out.append(": constraint ").append(name));
                } else {
                    // Redacted whole, then cut, so the cut can never leave half a secret.
                    out.append(": ")
                            .append(LogRedactor.cap(LogRedactor.redact(message), MAXIMUM_MESSAGE));
                }
            }
            StackTraceElementProxy[] trace = cause.getStackTraceElementProxyArray();
            if (trace == null) {
                continue;
            }
            for (StackTraceElementProxy frame : trace) {
                if (frames >= MAXIMUM_FRAMES) {
                    break;
                }
                StackTraceElement element = frame.getStackTraceElement();
                if (element != null && LevelScope.isBudgetOwl(element.getClassName())) {
                    out.append("\n  at ").append(element);
                    frames++;
                }
            }
        }
        return out.length() > MAXIMUM_LENGTH ? out.substring(0, MAXIMUM_LENGTH) : out.toString();
    }
}
