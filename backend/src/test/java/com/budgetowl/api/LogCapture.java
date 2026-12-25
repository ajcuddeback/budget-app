package com.budgetowl.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.LoggerFactory;

/**
 * Everything logged while it is open, with the root logger at the level given — what an operator
 * sees after turning that level on. The list is copy-on-write because request threads, the
 * connection pool and Hibernate all log into it at once.
 */
public final class LogCapture implements AutoCloseable {

    private static final int MAXIMUM_CAUSES = 16;

    private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    private final ListAppender<ILoggingEvent> captured = new ListAppender<>();
    private final Level before;

    private LogCapture(Level level) {
        before = root.getLevel();
        captured.list = new CopyOnWriteArrayList<>();
        captured.start();
        root.addAppender(captured);
        root.setLevel(level);
    }

    public static LogCapture at(Level level) {
        return new LogCapture(level);
    }

    public List<ILoggingEvent> events() {
        return List.copyOf(captured.list);
    }

    /** {@code logger message}, one per event, for asserting that the capture is working. */
    public List<String> lines() {
        return events().stream()
                .map(event -> event.getLoggerName() + " " + event.getFormattedMessage())
                .toList();
    }

    /** The logger and level of every event that carries {@code secret} anywhere in it. */
    public List<String> carrying(String secret) {
        return events().stream()
                .filter(event -> everythingIn(event).contains(secret))
                .map(event -> event.getLoggerName() + " " + event.getLevel())
                .toList();
    }

    @Override
    public void close() {
        root.setLevel(before);
        root.detachAppender(captured);
    }

    /** The message, raw and formatted, its arguments, its MDC and every exception, in full. */
    private static String everythingIn(ILoggingEvent event) {
        StringBuilder all = new StringBuilder();
        all.append(event.getMessage()).append('\n').append(event.getFormattedMessage());
        Object[] arguments = event.getArgumentArray();
        if (arguments != null) {
            for (Object argument : arguments) {
                all.append('\n').append(argument);
            }
        }
        Map<String, String> mdc = event.getMDCPropertyMap();
        if (mdc != null) {
            mdc.forEach((key, value) -> all.append('\n').append(key).append('=').append(value));
        }
        int depth = 0;
        for (IThrowableProxy thrown = event.getThrowableProxy();
                thrown != null && depth < MAXIMUM_CAUSES;
                thrown = thrown.getCause(), depth++) {
            all.append('\n').append(thrown.getClassName()).append(": ");
            all.append(thrown.getMessage());
            for (IThrowableProxy suppressed : thrown.getSuppressed()) {
                all.append('\n').append(suppressed.getMessage());
            }
            for (StackTraceElementProxy frame : thrown.getStackTraceElementProxyArray()) {
                all.append('\n').append(frame.getSTEAsString());
            }
        }
        return all.toString();
    }
}
