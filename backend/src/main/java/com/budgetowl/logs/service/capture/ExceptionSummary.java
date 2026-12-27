package com.budgetowl.logs.service.capture;

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogRedactor;
import jakarta.persistence.PersistenceException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.hibernate.JDBCException;
import org.springframework.dao.DataAccessException;

/**
 * The part of an exception worth storing (docs/features/logs.md rule 2): each cause's class and
 * message, and up to {@link #MAXIMUM_FRAMES} frames from Budget Owl's own code. Never the whole
 * trace: it is long, it is mostly the framework, and the console log still has it.
 *
 * <p><b>Two steps, on two threads.</b> {@link #snapshot} runs on the thread that logged, inside the
 * appender, and only copies: class names, each message cut at a word to {@link #RAW_MESSAGE}, our
 * own frames. No pattern runs there, so a hostile message costs the request nothing. {@link
 * Snapshot#render} runs on the writer thread, and redacts each message before it cuts it.
 *
 * <p><b>A database exception keeps no message at all</b>, anywhere in its chain, only its
 * constraint's name: the message can quote the refused row (a password, a token, an amount —
 * gotchas.md). A chain is the database's if any link is an {@link SQLException}, a Spring {@link
 * DataAccessException}, a JPA {@code PersistenceException} or a Hibernate {@code JDBCException},
 * checked with {@code instanceof} as {@code RedactedThrowable} does, or, for a proxy that carries
 * no throwable, if a class name looks like one.
 */
final class ExceptionSummary {

    static final int MAXIMUM_CAUSES = 5;
    static final int MAXIMUM_FRAMES = 12;
    static final int MAXIMUM_MESSAGE = 500;

    /**
     * A cause's message is cut to this, at a word, before it waits in the queue: twice the stored
     * cap, so redaction still sees a whole token at the stored cut.
     */
    static final int RAW_MESSAGE = 1_000;

    /** Built well past the stored cap, so the cap rather than this decides where it ends. */
    static final int MAXIMUM_LENGTH = 6_000;

    /**
     * Class names that mark a database exception, for a proxy that carries no throwable to test. A
     * wrapper such as Spring's is as likely to quote the row as the driver's own.
     */
    private static final List<String> DATABASE_MARKERS =
            List.of(
                    "SQLException",
                    "org.postgresql.",
                    "org.hibernate.exception.",
                    "JDBCException",
                    "PersistenceException",
                    "DataIntegrityViolation",
                    "DataAccessException",
                    "ConstraintViolation",
                    "DuplicateKey",
                    "BadSqlGrammar",
                    "UncategorizedSQL");

    private static final Pattern CONSTRAINT =
            Pattern.compile("(?i)constraint \"([a-z0-9_]{1,63})\"");

    /** One link of the chain as it was logged. {@code message} is null when it is not kept. */
    record Cause(String className, String message, String constraint, List<String> frames) {}

    /** What the logging thread copied; nothing in it is redacted yet. */
    record Snapshot(List<Cause> causes) {

        Snapshot {
            causes = List.copyOf(causes);
        }

        /** The stored summary: redacted, each message then cut. Run on the writer thread. */
        String render() {
            StringBuilder out = new StringBuilder();
            for (int depth = 0; depth < causes.size(); depth++) {
                Cause cause = causes.get(depth);
                if (depth > 0) {
                    out.append("\nCaused by: ");
                }
                out.append(cause.className());
                if (cause.constraint() != null) {
                    out.append(": constraint ").append(cause.constraint());
                } else if (cause.message() != null) {
                    // Redacted whole, then cut, so the cut can never leave half a secret. Its own
                    // line breaks become spaces: one cause, one line.
                    String redacted = LogRedactor.redact(cause.message());
                    out.append(": ")
                            .append(
                                    LogRedactor.cap(
                                            redacted.replaceAll("[\\r\\n]+", " "),
                                            MAXIMUM_MESSAGE));
                }
                for (String frame : cause.frames()) {
                    out.append("\n  at ").append(frame);
                }
                if (out.length() >= MAXIMUM_LENGTH) {
                    break;
                }
            }
            return out.length() > MAXIMUM_LENGTH
                    ? out.substring(0, MAXIMUM_LENGTH)
                    : out.toString();
        }
    }

    private ExceptionSummary() {}

    /**
     * Copies what is needed of {@code thrown}, cheaply, on the thread that logged it. Null for no
     * exception.
     */
    static Snapshot snapshot(IThrowableProxy thrown) {
        if (thrown == null) {
            return null;
        }
        boolean database = fromTheDatabase(thrown);
        List<Cause> causes = new ArrayList<>(MAXIMUM_CAUSES);
        int frames = 0;
        IThrowableProxy cause = thrown;
        for (int depth = 0; cause != null && depth < MAXIMUM_CAUSES; depth++) {
            String message = cause.getMessage();
            String constraint = null;
            String kept = null;
            if (message != null && !message.isBlank()) {
                if (database) {
                    // The constraint's name is what a reader needs, and all that is kept.
                    constraint = constraintOf(message).orElse(null);
                } else {
                    kept = LogRedactor.cutBeforeRedacting(message, RAW_MESSAGE);
                }
            }
            List<String> own = new ArrayList<>();
            StackTraceElementProxy[] trace = cause.getStackTraceElementProxyArray();
            if (trace != null) {
                for (StackTraceElementProxy frame : trace) {
                    if (frames >= MAXIMUM_FRAMES) {
                        break;
                    }
                    StackTraceElement element = frame.getStackTraceElement();
                    if (element != null && LevelScope.isBudgetOwl(element.getClassName())) {
                        own.add(element.toString());
                        frames++;
                    }
                }
            }
            causes.add(new Cause(cause.getClassName(), kept, constraint, own));
            cause = cause.getCause();
        }
        return new Snapshot(causes);
    }

    /**
     * Whether any link of the chain is the database's. The throwable itself when the proxy has it
     * (Logback's own always does), by {@code instanceof}; else by class name.
     */
    static boolean fromTheDatabase(IThrowableProxy thrown) {
        if (thrown instanceof ThrowableProxy proxy
                && proxy.getThrowable() != null
                && anyLinkIsTheDatabases(proxy.getThrowable())) {
            return true;
        }
        for (IThrowableProxy link = thrown; link != null; link = link.getCause()) {
            if (namedLikeTheDatabase(link.getClassName())) {
                return true;
            }
        }
        return false;
    }

    static boolean anyLinkIsTheDatabases(Throwable thrown) {
        int depth = 0;
        for (Throwable link = thrown; link != null && depth < 32; link = link.getCause(), depth++) {
            if (link instanceof SQLException
                    || link instanceof DataAccessException
                    || link instanceof PersistenceException
                    || link instanceof JDBCException
                    || namedLikeTheDatabase(link.getClass().getName())) {
                return true;
            }
            if (link.getCause() == link) {
                break;
            }
        }
        return false;
    }

    static boolean namedLikeTheDatabase(String className) {
        return className != null && DATABASE_MARKERS.stream().anyMatch(className::contains);
    }

    static Optional<String> constraintOf(String message) {
        Matcher matcher =
                CONSTRAINT.matcher(
                        message.length() > 2_000 ? message.substring(0, 2_000) : message);
        return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
    }
}
