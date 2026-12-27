package com.budgetowl.logs.persistence;

import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import com.budgetowl.logs.domain.StoredLevel;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Retention ({@code log_settings}, one row) and the levels the administrator set ({@code
 * log_levels}), V100. Plain JDBC with bound parameters, like {@link AppLogRepository}.
 */
@Repository
public class LogSettingsRepository {

    /** The one settings row. */
    public record Retention(int days, long version, Instant changedAt, UUID changedBy) {}

    private final JdbcTemplate jdbc;

    public LogSettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Retention retention() {
        return jdbc.queryForObject(
                "SELECT retention_days, version, updated_at, updated_by FROM log_settings"
                        + " WHERE id = 1",
                (row, number) ->
                        new Retention(
                                row.getInt("retention_days"),
                                row.getLong("version"),
                                row.getTimestamp("updated_at").toInstant(),
                                row.getObject("updated_by", UUID.class)));
    }

    /**
     * Sets the retention if the row is still at {@code expectedVersion}.
     *
     * @return false when another change got there first: the caller answers {@code 409}
     */
    public boolean updateRetention(int days, long expectedVersion, UUID actorId, Instant now) {
        return jdbc.update(
                        """
                        UPDATE log_settings
                           SET retention_days = ?, version = version + 1,
                               updated_at = ?, updated_by = ?
                         WHERE id = 1 AND version = ?
                        """,
                        days,
                        Timestamp.from(now),
                        actorId,
                        expectedVersion)
                == 1;
    }

    public List<StoredLevel> levels() {
        return jdbc.query(
                "SELECT area, level, expires_at, updated_at, updated_by FROM log_levels",
                (row, number) -> {
                    Timestamp expires = row.getTimestamp("expires_at");
                    return new StoredLevel(
                            LevelScope.valueOf(row.getString("area")),
                            Severity.valueOf(row.getString("level")),
                            expires == null ? null : expires.toInstant(),
                            row.getTimestamp("updated_at").toInstant(),
                            row.getObject("updated_by", UUID.class));
                });
    }

    /** Stores a level that is not the default; one row per scope. */
    public void saveLevel(StoredLevel level) {
        jdbc.update(
                """
                INSERT INTO log_levels (area, level, expires_at, created_at, updated_at, updated_by)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (area) DO UPDATE
                   SET level = EXCLUDED.level, expires_at = EXCLUDED.expires_at,
                       updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by
                """,
                level.scope().name(),
                level.level().name(),
                level.expiresAt() == null ? null : Timestamp.from(level.expiresAt()),
                Timestamp.from(level.changedAt()),
                Timestamp.from(level.changedAt()),
                level.changedBy());
    }

    /** Back to the default. */
    public void deleteLevel(LevelScope scope) {
        jdbc.update("DELETE FROM log_levels WHERE area = ?", scope.name());
    }

    /**
     * Removes every level whose time has passed, and says which: each instance may race to do this,
     * and only the one whose delete took the row reports it.
     */
    public List<LevelScope> deleteExpired(Instant now) {
        return jdbc.query(
                "DELETE FROM log_levels WHERE expires_at IS NOT NULL AND expires_at <= ?"
                        + " RETURNING area",
                (row, number) -> LevelScope.valueOf(row.getString("area")),
                Timestamp.from(now));
    }
}
