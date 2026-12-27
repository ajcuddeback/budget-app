package com.budgetowl.logs.service.capture;

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import com.budgetowl.logs.domain.LevelScope;

/**
 * The part of an exception worth storing (docs/features/logs.md rule 2): each cause's class and
 * message, and up to {@link #MAXIMUM_FRAMES} frames from Budget Owl's own code. Never the whole
 * trace: it is long, it is mostly the framework, and the console log still has it.
 *
 * <p>Not redacted here; the writer redacts the summary with the message.
 */
final class ExceptionSummary {

    static final int MAXIMUM_CAUSES = 5;
    static final int MAXIMUM_FRAMES = 12;
    static final int MAXIMUM_MESSAGE = 500;

    /** Built well past the stored cap, so the cap rather than this decides where it ends. */
    static final int MAXIMUM_LENGTH = 6_000;

    private ExceptionSummary() {}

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
                out.append(": ")
                        .append(
                                message.length() > MAXIMUM_MESSAGE
                                        ? message.substring(0, MAXIMUM_MESSAGE) + "…"
                                        : message);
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
