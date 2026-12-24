package com.budgetowl.admin.service;

import com.budgetowl.admin.persistence.DatabaseHealthRepository;
import com.budgetowl.admin.service.SystemHealthView.Database;
import com.budgetowl.admin.service.SystemHealthView.Table;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * System health's database half, in one read-only transaction of its own (ADR-0070).
 *
 * <p>Its own bean, so the transaction — and the pooled connection it holds — covers the statements
 * and nothing else. The backup notes are files on a mount another program writes, and a file read
 * that stalls must never be the thing holding a connection: {@link SystemHealthService} reads them
 * before it calls this.
 *
 * <p>Called only by {@link SystemHealthService#health}, after the administrator check.
 */
@Service
public class DatabaseHealthReader {

    /** What every statement here is held to, and what {@link #read} checks it was given. */
    static final String STATEMENT_TIMEOUT = "5s";

    /** The database's figures, and the zone the administrator chose (null for none yet). */
    public record Snapshot(Database database, String chosenZone) {}

    private final DatabaseHealthRepository database;
    private final InstanceSettingsRepository settings;

    public DatabaseHealthReader(
            DatabaseHealthRepository database, InstanceSettingsRepository settings) {
        this.database = database;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Snapshot read() {
        database.limitStatementTime();
        // Checked, not assumed: the counts below are the statements that could run long, and a
        // bound that did not take (no transaction, a pool that resets it) would leave them
        // unbounded. Refused here rather than run without it.
        String bound = database.statementTimeout();
        if (!STATEMENT_TIMEOUT.equals(bound)) {
            throw new IllegalStateException("health queries are not time-bounded: " + bound);
        }
        String chosenZone = settings.findCurrent().map(s -> s.timeZone()).orElse(null);
        return new Snapshot(
                new Database(
                        database.databaseSizeBytes(),
                        database.serverVersion(),
                        database.largestTables(SystemHealthService.LARGEST_TABLES).stream()
                                .map(t -> new Table(t.name(), t.bytes()))
                                .toList(),
                        database.rowCounts()),
                chosenZone);
    }
}
