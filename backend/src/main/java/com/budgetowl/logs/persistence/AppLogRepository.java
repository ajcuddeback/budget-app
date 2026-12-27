package com.budgetowl.logs.persistence;

import com.budgetowl.logs.domain.LogArea;
import com.budgetowl.logs.domain.LogFilter;
import com.budgetowl.logs.domain.LogRow;
import com.budgetowl.logs.domain.Severity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The stored log, {@code app_logs} (V100, ADR-0090).
 *
 * <p><b>Plain JDBC, not JPA</b>: the capture writes from its own thread with no persistence
 * context, and Hibernate's own logging must never be what a log write produces.
 *
 * <p><b>Every value is a bound parameter.</b> The only SQL assembled at run time is a choice among
 * fixed fragments ({@link #where}); nothing from a request is ever part of the text. A search is a
 * {@code LIKE} whose pattern {@link LogFilter#likePattern} escaped.
 *
 * <p>Not household-scoped, and not financial: a log row holds no money, no name and no account
 * (docs/features/logs.md rule 2), and the instance administrator — not a household role — reads it.
 */
@Repository
public class AppLogRepository {

    /** How much the storage block can say, read in one go. */
    public record Storage(long rows, Instant oldestAt, long bytes) {}

    private static final String COLUMNS =
            "id, logged_at, level, area, logger, thread, message, exception, correlation_id,"
                    + " household_id";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public AppLogRepository(JdbcTemplate jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    /** One batch from the capture: a single round trip. */
    public void insertBatch(List<LogRow> rows) {
        jdbc.batchUpdate(
                "INSERT INTO app_logs (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rows,
                rows.size(),
                (statement, row) -> {
                    statement.setObject(1, row.id());
                    statement.setTimestamp(2, Timestamp.from(row.loggedAt()));
                    statement.setString(3, row.level().name());
                    statement.setString(4, row.area().name());
                    statement.setString(5, row.logger());
                    statement.setString(6, row.thread());
                    statement.setString(7, row.message());
                    statement.setString(8, row.exception());
                    statement.setString(9, row.correlationId());
                    statement.setObject(10, row.householdId());
                });
    }

    /** Bounds every statement after it in the current transaction, as System health does. */
    public void limitStatementTime() {
        jdbc.execute("SET LOCAL statement_timeout = '10s'");
    }

    /** One page, newest first. */
    public List<LogRow> search(LogFilter filter, long offset, int limit) {
        MapSqlParameterSource params = params(filter);
        params.addValue("limit", limit);
        params.addValue("offset", offset);
        return named.query(
                "SELECT "
                        + COLUMNS
                        + " FROM app_logs"
                        + where(filter)
                        + " ORDER BY logged_at DESC, id DESC LIMIT :limit OFFSET :offset",
                params,
                (result, number) -> row(result));
    }

    /** How many match, for the page envelope. */
    public long count(LogFilter filter) {
        Long count =
                named.queryForObject(
                        "SELECT count(*) FROM app_logs" + where(filter),
                        params(filter),
                        Long.class);
        return count == null ? 0 : count;
    }

    public Optional<LogRow> findById(UUID id) {
        return jdbc
                .query(
                        "SELECT " + COLUMNS + " FROM app_logs WHERE id = ?",
                        (result, number) -> row(result),
                        id)
                .stream()
                .findFirst();
    }

    /**
     * Deletes up to {@code batch} rows logged before {@code cutoff}. {@code SKIP LOCKED}, so two
     * instances purging at once take different rows and neither waits.
     *
     * @return how many were deleted
     */
    public int deleteOlderThan(Instant cutoff, int batch) {
        return jdbc.update(
                """
                DELETE FROM app_logs
                 WHERE id IN (SELECT id FROM app_logs
                               WHERE logged_at < ?
                               LIMIT ?
                               FOR UPDATE SKIP LOCKED)
                """,
                Timestamp.from(cutoff),
                batch);
    }

    /**
     * Deletes up to {@code batch} of the oldest rows past the newest {@code keep}.
     *
     * @return how many were deleted
     */
    public int deleteOldestBeyond(long keep, int batch) {
        return jdbc.update(
                """
                DELETE FROM app_logs
                 WHERE id IN (SELECT id FROM app_logs
                               WHERE logged_at <= (SELECT logged_at FROM app_logs
                                                    ORDER BY logged_at DESC
                                                    OFFSET ? LIMIT 1)
                               ORDER BY logged_at ASC
                               LIMIT ?
                               FOR UPDATE SKIP LOCKED)
                """,
                keep,
                batch);
    }

    public long rowCount() {
        Long rows = jdbc.queryForObject("SELECT count(*) FROM app_logs", Long.class);
        return rows == null ? 0 : rows;
    }

    /** Rows, the oldest entry, and the table's size with its indexes. */
    public Storage storage() {
        return jdbc.queryForObject(
                """
                SELECT (SELECT count(*) FROM app_logs) AS rows,
                       (SELECT min(logged_at) FROM app_logs) AS oldest,
                       pg_total_relation_size('app_logs') AS bytes
                """,
                (row, number) -> {
                    Timestamp oldest = row.getTimestamp("oldest");
                    return new Storage(
                            row.getLong("rows"),
                            oldest == null ? null : oldest.toInstant(),
                            row.getLong("bytes"));
                });
    }

    /** Fixed fragments only, chosen by which filters are present. */
    private static String where(LogFilter filter) {
        StringBuilder where = new StringBuilder(" WHERE logged_at >= :from AND logged_at < :to");
        if (filter.lowest() != null) {
            where.append(" AND level IN (:levels)");
        }
        if (filter.area() != null) {
            where.append(" AND area = :area");
        }
        if (filter.text() != null) {
            where.append(
                    " AND (message ILIKE :text ESCAPE '\\' OR logger ILIKE :text ESCAPE '\\')");
        }
        if (filter.correlationId() != null) {
            where.append(" AND correlation_id = :correlationId");
        }
        return where.toString();
    }

    private static MapSqlParameterSource params(LogFilter filter) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("from", Timestamp.from(filter.from()))
                        .addValue("to", Timestamp.from(filter.to()));
        if (filter.lowest() != null) {
            params.addValue("levels", filter.lowest().andWorse());
        }
        if (filter.area() != null) {
            params.addValue("area", filter.area().name());
        }
        if (filter.text() != null) {
            params.addValue("text", filter.likePattern());
        }
        if (filter.correlationId() != null) {
            params.addValue("correlationId", filter.correlationId());
        }
        return params;
    }

    private static LogRow row(ResultSet row) throws SQLException {
        return new LogRow(
                row.getObject("id", UUID.class),
                row.getTimestamp("logged_at").toInstant(),
                Severity.valueOf(row.getString("level")),
                LogArea.valueOf(row.getString("area")),
                row.getString("logger"),
                row.getString("thread"),
                row.getString("message"),
                row.getString("exception"),
                row.getString("correlation_id"),
                row.getObject("household_id", UUID.class));
    }
}
