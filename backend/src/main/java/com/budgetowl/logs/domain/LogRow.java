package com.budgetowl.logs.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One stored log event, redacted and within every cap (docs/features/logs.md rule 2). The capture
 * builds it; the database's CHECKs and column widths are the backstop.
 *
 * @param exception a summary, or null when the event carried none
 * @param correlationId the request's or job run's id, or null
 * @param householdId where the code had resolved one, or null
 */
public record LogRow(
        UUID id,
        Instant loggedAt,
        Severity level,
        LogArea area,
        String logger,
        String thread,
        String message,
        String exception,
        String correlationId,
        UUID householdId) {

    public static final int MAXIMUM_LOGGER = 200;
    public static final int MAXIMUM_THREAD = 100;
    public static final int MAXIMUM_MESSAGE = 2_000;
    public static final int MAXIMUM_EXCEPTION = 4_000;
    public static final int MAXIMUM_CORRELATION_ID = 64;

    public LogRow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(loggedAt, "loggedAt");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(area, "area");
        Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(thread, "thread");
        Objects.requireNonNull(message, "message");
        if (logger.length() > MAXIMUM_LOGGER
                || thread.length() > MAXIMUM_THREAD
                || message.length() > MAXIMUM_MESSAGE
                || exception != null && exception.length() > MAXIMUM_EXCEPTION
                || correlationId != null && !CorrelationIds.isValid(correlationId)) {
            throw new IllegalArgumentException("a log row over its caps");
        }
    }
}
