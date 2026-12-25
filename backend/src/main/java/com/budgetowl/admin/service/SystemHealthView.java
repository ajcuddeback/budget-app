package com.budgetowl.admin.service;

import com.budgetowl.admin.domain.CountedTable;
import com.budgetowl.bank.service.ConnectionsKeySource;
import com.budgetowl.common.jobs.JobStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What System health shows: the server, the database, the last backup, and the background jobs
 * (docs/features/system-health.md, ADR-0070).
 *
 * <p><b>No financial data, no secret and nothing about the machine beyond the app.</b> Not an
 * amount, a name or a household; not a connection string, a host name, an environment value or a
 * path. Sizes and counts are storage figures.
 *
 * @param checkedAt the server's time when this was put together
 * @param timeZone the zone "today" is read in (ADR-0053); {@code UTC} until one is chosen
 * @param timeZoneChosen whether an administrator has chosen it
 * @param startedAt when this server process started
 * @param schema the last migration, as Flyway left it at start-up; null if not recorded
 * @param databaseDisk whether the api can see the database's disk itself. It cannot, in the shipped
 *     Compose stack, so it says so and the disk figures come from the backup record
 * @param lastFailure the latest backup attempt, when it failed after the last good backup; null
 *     otherwise (ADR-0070)
 * @param warnings what is worth a look, worked out here so the web and the phone agree
 * @param connectionsKeySource where the connections key came from (ADR-0077): never the key, its id
 *     or the key file's path
 * @param connectionsKeyWarnings codes for what is wrong with the key, if anything (ADR-0077)
 */
public record SystemHealthView(
        Instant checkedAt,
        String version,
        String timeZone,
        boolean timeZoneChosen,
        Instant startedAt,
        SchemaAtStartup.Schema schema,
        Database database,
        boolean databaseDiskVisible,
        BackupRecord backup,
        BackupFailure lastFailure,
        List<JobStatus> jobs,
        List<Warning> warnings,
        Thresholds thresholds,
        ConnectionsKeySource connectionsKeySource,
        List<String> connectionsKeyWarnings) {

    /**
     * @param sizeBytes the whole database
     * @param postgresVersion e.g. {@code 16.6}
     */
    public record Database(
            long sizeBytes,
            String postgresVersion,
            List<Table> largestTables,
            Map<CountedTable, Long> rowCounts) {}

    /** One table's size on disk, with its indexes. A schema name, not anybody's data. */
    public record Table(String name, long bytes) {}

    /**
     * One thing worth a look.
     *
     * @param job the job it is about, for the two job codes; null otherwise
     * @param at when it happened, for {@code BACKUP_FAILED}; null otherwise
     */
    public record Warning(WarningCode code, String job, Instant at) {

        public Warning(WarningCode code, String job) {
            this(code, job, null);
        }
    }

    /** On the wire as its name; the clients hold the words. */
    public enum WarningCode {
        BACKUP_FAILED,
        NO_BACKUP_RECORD,
        BACKUP_UNREADABLE,
        BACKUP_OLD,
        DATABASE_DISK_LOW,
        BACKUP_DISK_LOW,
        JOB_FAILED,
        JOB_OVERDUE
    }

    /** The cues' settings, so the page can say what "old" and "low" mean here. */
    public record Thresholds(long backupStaleAfterHours, int diskFreeWarningPercent) {}
}
