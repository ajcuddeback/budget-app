package com.budgetowl.logs.persistence;

import com.budgetowl.logs.domain.AdminAuditAction;
import com.budgetowl.logs.domain.AdminAuditEntry;
import com.budgetowl.logs.domain.AdminAuditEvent;
import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.LogExportFormat;
import com.budgetowl.logs.domain.Severity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The logging audit trail, {@code admin_audit_events} (V99, ADR-0090). Append-only: there is an
 * insert, a read of the newest, and the purge's delete of rows past a year, which the table's
 * trigger refuses for anything younger.
 *
 * <p>The detail is built by PostgreSQL from bound values ({@code jsonb_build_object}), so no JSON
 * is ever assembled from text here, and every value in it is an enum, a number or an instant.
 */
@Repository
public class AdminAuditRepository {

    private final JdbcTemplate jdbc;

    public AdminAuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(AdminAuditEvent event) {
        jdbc.update(
                """
                INSERT INTO admin_audit_events (id, occurred_at, actor_user_id, action, detail)
                VALUES (?, ?, ?, ?, jsonb_strip_nulls(jsonb_build_object(
                    'area', ?::text, 'level', ?::text, 'expiresAt', ?::timestamptz,
                    'retentionDays', ?::integer, 'format', ?::text, 'rows', ?::integer,
                    'truncated', ?::boolean)))
                """,
                event.id(),
                Timestamp.from(event.occurredAt()),
                event.actorUserId(),
                event.action().name(),
                event.area() == null ? null : event.area().name(),
                event.level() == null ? null : event.level().name(),
                event.expiresAt() == null ? null : Timestamp.from(event.expiresAt()),
                event.retentionDays(),
                event.format() == null ? null : event.format().name(),
                event.rows(),
                event.truncated());
    }

    /** The newest {@code limit} rows, newest first. */
    public List<AdminAuditEntry> newest(int limit) {
        return jdbc.query(
                """
                SELECT e.id, e.occurred_at, e.actor_user_id, e.action,
                       e.detail->>'area' AS area, e.detail->>'level' AS level,
                       (e.detail->>'expiresAt')::timestamptz AS expires_at,
                       (e.detail->>'retentionDays')::integer AS retention_days,
                       e.detail->>'format' AS format,
                       (e.detail->>'rows')::integer AS row_count,
                       (e.detail->>'truncated')::boolean AS truncated,
                       u.display_name
                  FROM admin_audit_events e
                  LEFT JOIN users u ON u.id = e.actor_user_id
                 ORDER BY e.occurred_at DESC, e.id DESC
                 LIMIT ?
                """,
                (row, number) -> entry(row),
                limit);
    }

    /**
     * Deletes up to {@code batch} rows that occurred before {@code cutoff} and were written more
     * than 365 days ago, the table's own rule (V99's trigger refuses anything younger, so asking
     * for it would fail the batch). {@code SKIP LOCKED}, so two instances purging at once take
     * different rows.
     *
     * @return how many were deleted
     */
    public int deleteOlderThan(Instant cutoff, int batch) {
        return jdbc.update(
                """
                DELETE FROM admin_audit_events
                 WHERE id IN (SELECT id FROM admin_audit_events
                               WHERE occurred_at < ?
                                 AND created_at < now() - interval '365 days'
                               LIMIT ?
                               FOR UPDATE SKIP LOCKED)
                """,
                Timestamp.from(cutoff),
                batch);
    }

    private static AdminAuditEntry entry(ResultSet row) throws SQLException {
        Timestamp expires = row.getTimestamp("expires_at");
        String format = row.getString("format");
        Integer retention = row.getObject("retention_days", Integer.class);
        Integer rows = row.getObject("row_count", Integer.class);
        Boolean truncated = row.getObject("truncated", Boolean.class);
        AdminAuditEvent event =
                new AdminAuditEvent(
                        row.getObject("id", UUID.class),
                        row.getTimestamp("occurred_at").toInstant(),
                        row.getObject("actor_user_id", UUID.class),
                        AdminAuditAction.valueOf(row.getString("action")),
                        named(LevelScope.class, row.getString("area")).orElse(null),
                        named(Severity.class, row.getString("level")).orElse(null),
                        expires == null ? null : expires.toInstant(),
                        retention,
                        named(LogExportFormat.class, format).orElse(null),
                        rows,
                        truncated);
        return new AdminAuditEntry(event, row.getString("display_name"));
    }

    /** An enum by its stored name; empty for none, or for a name this release does not know. */
    private static <E extends Enum<E>> Optional<E> named(Class<E> type, String name) {
        if (name == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Enum.valueOf(type, name));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }
}
