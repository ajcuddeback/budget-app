package com.budgetowl.admin.web;

import com.budgetowl.admin.domain.CountedTable;
import com.budgetowl.admin.service.BackupFailure;
import com.budgetowl.admin.service.BackupRecord;
import com.budgetowl.admin.service.SchemaAtStartup;
import com.budgetowl.admin.service.SystemHealthView;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /api/admin/health}'s body (docs/features/system-health.md, ADR-0070).
 *
 * <p><b>Nothing here names the machine.</b> No connection string, host, port, user, path or
 * environment value has a field, and {@code SystemHealthIT} asserts against the response
 * <em>text</em> that none appears. Sizes are bytes and counts are rows: numbers, not money, so
 * plain JSON numbers.
 */
public final class HealthResponses {

    private HealthResponses() {}

    /**
     * @param uptimeSeconds since this server process started; never negative
     * @param databaseDiskVisible false: the api cannot see the database's disk (see {@code
     *     backup.databaseDisk} for the figure as of the last backup)
     * @param connectionsKeySource {@code ENVIRONMENT}, {@code MANAGED} or {@code UNAVAILABLE}:
     *     where the connections key came from (ADR-0077). Added in 0.8.0
     * @param connectionsKeyWarnings {@code STORED_UNREADABLE}, {@code FILE_UNUSED}: what is wrong
     *     with the key, if anything (ADR-0077). Added in 0.8.0
     */
    public record SystemHealthResponse(
            Instant checkedAt,
            String version,
            String timeZone,
            boolean timeZoneChosen,
            Instant startedAt,
            long uptimeSeconds,
            SchemaResponse schema,
            DatabaseResponse database,
            boolean databaseDiskVisible,
            BackupResponse backup,
            List<JobResponse> jobs,
            List<WarningResponse> warnings,
            ThresholdsResponse thresholds,
            String connectionsKeySource,
            List<String> connectionsKeyWarnings) {

        static SystemHealthResponse of(SystemHealthView view) {
            long uptime = Duration.between(view.startedAt(), view.checkedAt()).toSeconds();
            return new SystemHealthResponse(
                    view.checkedAt(),
                    view.version(),
                    view.timeZone(),
                    view.timeZoneChosen(),
                    view.startedAt(),
                    Math.max(0, uptime),
                    SchemaResponse.of(view.schema()),
                    DatabaseResponse.of(view.database()),
                    view.databaseDiskVisible(),
                    BackupResponse.of(view.backup(), view.lastFailure()),
                    view.jobs().stream().map(JobResponse::of).toList(),
                    view.warnings().stream()
                            .map(w -> new WarningResponse(w.code().name(), w.job(), w.at()))
                            .toList(),
                    new ThresholdsResponse(
                            view.thresholds().backupStaleAfterHours(),
                            view.thresholds().diskFreeWarningPercent()),
                    view.connectionsKeySource().name(),
                    view.connectionsKeyWarnings());
        }
    }

    /** The last migration, as of start-up. Null when it was not recorded. */
    public record SchemaResponse(
            String version, String description, Instant appliedAt, int appliedThisStart) {

        static SchemaResponse of(SchemaAtStartup.Schema schema) {
            return schema == null
                    ? null
                    : new SchemaResponse(
                            schema.version(),
                            schema.description(),
                            schema.appliedAt(),
                            schema.appliedThisStart());
        }
    }

    /**
     * @param rowCounts in a fixed order; {@code table} is a {@code CountedTable} name
     */
    public record DatabaseResponse(
            long sizeBytes,
            String postgresVersion,
            List<TableResponse> largestTables,
            List<RowCountResponse> rowCounts) {

        static DatabaseResponse of(SystemHealthView.Database database) {
            return new DatabaseResponse(
                    database.sizeBytes(),
                    database.postgresVersion(),
                    database.largestTables().stream()
                            .map(t -> new TableResponse(t.name(), t.bytes()))
                            .toList(),
                    database.rowCounts().entrySet().stream()
                            .map(HealthResponses::rowCount)
                            .toList());
        }
    }

    private static RowCountResponse rowCount(Map.Entry<CountedTable, Long> entry) {
        return new RowCountResponse(entry.getKey().name(), entry.getValue());
    }

    public record TableResponse(String name, long sizeBytes) {}

    public record RowCountResponse(String table, long rows) {}

    /**
     * @param state {@code RECORDED}, {@code NONE} or {@code UNREADABLE}; every other field but
     *     {@code lastFailure} is null unless it is {@code RECORDED}
     * @param lastFailure the latest attempt, if it failed after the last good backup; else null
     */
    public record BackupResponse(
            String state,
            Instant finishedAt,
            Long sizeBytes,
            Boolean encrypted,
            String label,
            DiskResponse databaseDisk,
            DiskResponse backupDisk,
            FailureResponse lastFailure) {

        static BackupResponse of(BackupRecord backup, BackupFailure failure) {
            return new BackupResponse(
                    backup.state().name(),
                    backup.finishedAt(),
                    backup.sizeBytes(),
                    backup.encrypted(),
                    backup.label(),
                    DiskResponse.of(backup.databaseDisk()),
                    DiskResponse.of(backup.backupDisk()),
                    failure == null
                            ? null
                            : new FailureResponse(failure.failedAt(), failure.reason()));
        }
    }

    /**
     * The latest backup attempt, when it failed after the last good one (ADR-0070).
     *
     * @param reason the stage it stopped at, one fixed word: {@code settings}, {@code database},
     *     {@code dump}, {@code check}, {@code sign} or {@code rotation}. Never a message
     */
    public record FailureResponse(Instant failedAt, String reason) {}

    public record DiskResponse(long freeBytes, long totalBytes, int freePercent) {

        static DiskResponse of(BackupRecord.Disk disk) {
            return disk == null
                    ? null
                    : new DiskResponse(disk.freeBytes(), disk.totalBytes(), disk.freePercent());
        }
    }

    /**
     * @param key the job's stable name; a client that does not know it shows a generic label
     * @param everySeconds how long the scheduler waits between runs
     * @param lastResult {@code SUCCEEDED}, {@code PARTLY_FAILED}, {@code FAILED} or {@code
     *     SKIPPED}; null before the first run finishes
     */
    public record JobResponse(
            String key,
            long everySeconds,
            boolean running,
            Instant lastStartedAt,
            Instant lastFinishedAt,
            String lastResult,
            Instant lastSucceededAt,
            int consecutiveFailures) {

        static JobResponse of(JobStatus job) {
            JobResult result = job.lastResult();
            return new JobResponse(
                    job.key(),
                    job.every().toSeconds(),
                    job.running(),
                    job.lastStartedAt(),
                    job.lastFinishedAt(),
                    result == null ? null : result.name(),
                    job.lastSucceededAt(),
                    job.consecutiveFailures());
        }
    }

    /**
     * @param job the job's key, for {@code JOB_FAILED} and {@code JOB_OVERDUE}; else null
     * @param at when it happened, for {@code BACKUP_FAILED}; else null
     */
    public record WarningResponse(String code, String job, Instant at) {}

    public record ThresholdsResponse(long backupStaleAfterHours, int diskFreeWarningPercent) {}
}
