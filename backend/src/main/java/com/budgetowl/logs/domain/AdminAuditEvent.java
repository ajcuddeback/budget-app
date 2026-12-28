package com.budgetowl.logs.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of the logging audit trail, {@code admin_audit_events} (V99, ADR-0090): who changed a
 * level or the retention, or downloaded the log, and what moved.
 *
 * <p>Only what moved, and nothing a person typed: an area and a level, a number of days, a file
 * format and a row count. Never a filter, a search term, a name or a secret. Each action fills its
 * own fields and leaves the rest null; the factories are the only way to make one.
 *
 * @param level for a level change, the level set; {@link Severity#INFO} means back to normal
 * @param expiresAt for a raised level, when it ends by itself
 */
public record AdminAuditEvent(
        UUID id,
        Instant occurredAt,
        UUID actorUserId,
        AdminAuditAction action,
        LevelScope area,
        Severity level,
        Instant expiresAt,
        Integer retentionDays,
        LogExportFormat format,
        Integer rows,
        Boolean truncated) {

    public AdminAuditEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(actorUserId, "actorUserId");
        Objects.requireNonNull(action, "action");
    }

    public static AdminAuditEvent levelChanged(
            UUID actorUserId, Instant at, LevelScope area, Severity level, Instant expiresAt) {
        return new AdminAuditEvent(
                UUID.randomUUID(),
                at,
                actorUserId,
                AdminAuditAction.LOG_LEVEL_CHANGED,
                Objects.requireNonNull(area, "area"),
                Objects.requireNonNull(level, "level"),
                expiresAt,
                null,
                null,
                null,
                null);
    }

    public static AdminAuditEvent retentionChanged(UUID actorUserId, Instant at, int days) {
        return new AdminAuditEvent(
                UUID.randomUUID(),
                at,
                actorUserId,
                AdminAuditAction.LOG_RETENTION_CHANGED,
                null,
                null,
                null,
                days,
                null,
                null,
                null);
    }

    public static AdminAuditEvent downloaded(
            UUID actorUserId, Instant at, LogExportFormat format, int rows, boolean truncated) {
        return new AdminAuditEvent(
                UUID.randomUUID(),
                at,
                actorUserId,
                AdminAuditAction.LOGS_DOWNLOADED,
                null,
                null,
                null,
                null,
                Objects.requireNonNull(format, "format"),
                rows,
                truncated);
    }
}
