package com.budgetowl.admin.persistence;

import com.budgetowl.admin.domain.CountedTable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What the database can say about its own size, for System health (ADR-0070).
 *
 * <p><b>Fixed statements, and no input.</b> Nothing here takes a parameter from a request: the
 * table names counted are constants of {@link CountedTable}, and every other statement is a
 * literal. The page cannot be made to run a query of anybody's choosing.
 *
 * <p><b>Read as the runtime role</b>, which owns nothing (ADR-0030). {@code pg_database_size} needs
 * {@code CONNECT} on the database, which the role has by connecting; {@code pg_total_relation_size}
 * needs no privilege on the table; {@code count(*)} needs {@code SELECT}, which V10 grants on every
 * table but Flyway's. {@code ApplicationRoleRestrictionsIT} proves each of those as that role
 * rather than as the owner the rest of the suite connects as.
 *
 * <p>Each call is meant to run inside the caller's read-only transaction, which {@link
 * #limitStatementTime} bounds: a count on a very large table is cut short rather than left to hold
 * a connection.
 */
@Repository
public class DatabaseHealthRepository {

    /** One table's size on disk, including its indexes and TOAST. */
    public record TableSize(String name, long bytes) {}

    private final JdbcTemplate jdbc;

    public DatabaseHealthRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Bounds every statement after it in the current transaction. */
    public void limitStatementTime() {
        jdbc.execute("SET LOCAL statement_timeout = '5s'");
    }

    /** The bound {@link #limitStatementTime} set, as PostgreSQL reports it: {@code 5s}. */
    public String statementTimeout() {
        return jdbc.queryForObject("SHOW statement_timeout", String.class);
    }

    /** The whole database, in bytes. */
    public long databaseSizeBytes() {
        Long bytes = jdbc.queryForObject("SELECT pg_database_size(current_database())", Long.class);
        return bytes == null ? 0 : bytes;
    }

    /** The application schema's largest tables, largest first. */
    public List<TableSize> largestTables(int limit) {
        return jdbc.query(
                """
                SELECT c.relname AS name, pg_total_relation_size(c.oid) AS bytes
                  FROM pg_class c
                  JOIN pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')
                 ORDER BY bytes DESC, name ASC
                 LIMIT ?
                """,
                (row, number) -> new TableSize(row.getString("name"), row.getLong("bytes")),
                limit);
    }

    /** Exact row counts of the tables that grow, in the enum's order. */
    public Map<CountedTable, Long> rowCounts() {
        Map<CountedTable, Long> counts = new EnumMap<>(CountedTable.class);
        for (CountedTable counted : CountedTable.values()) {
            // A literal from the enum, never a value from a request: see the class comment.
            Long rows = jdbc.queryForObject(counted.countStatement(), Long.class);
            counts.put(counted, rows == null ? Long.valueOf(0) : rows);
        }
        return counts;
    }

    /** {@code server_version}, e.g. {@code 16.6}; the part before any space or bracket. */
    public String serverVersion() {
        String version = jdbc.queryForObject("SHOW server_version", String.class);
        if (version == null) {
            return null;
        }
        int cut = version.indexOf(' ');
        return cut < 0 ? version : version.substring(0, cut);
    }
}
