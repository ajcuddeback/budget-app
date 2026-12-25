package com.budgetowl.admin.service;

import com.budgetowl.admin.service.SystemHealthView.Database;
import com.budgetowl.admin.service.SystemHealthView.Thresholds;
import com.budgetowl.admin.service.SystemHealthView.Warning;
import com.budgetowl.admin.service.SystemHealthView.WarningCode;
import com.budgetowl.bank.service.ConnectionsKeyCheck;
import com.budgetowl.bank.service.SecretSealer;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.config.HealthProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * System health: is this server alright (docs/features/system-health.md, ADR-0070).
 *
 * <p><b>Administrator-only</b> (ADR-0029), checked first, before a single statement runs. A
 * household {@code OWNER} is refused exactly like a {@code VIEWER}.
 *
 * <p><b>Read-only, and takes nothing from the request.</b> The database half runs in a read-only
 * transaction whose statements are bounded in time ({@link DatabaseHealthReader}); every statement
 * is fixed. Nothing here calls anything outside the server (ADR-0016): the backup record is a file
 * the host wrote, read through a read-only mount.
 */
@Service
public class SystemHealthService {

    /** How many of the largest tables the page lists. */
    static final int LARGEST_TABLES = 5;

    /** A job is overdue once it has not finished for twice its interval and this much longer. */
    static final Duration OVERDUE_GRACE = Duration.ofMinutes(15);

    private final AdministratorAccess administrators;
    private final DatabaseHealthReader database;
    private final BackupRecordReader backups;
    private final BackgroundJobs jobs;
    private final SchemaAtStartup schema;
    private final HealthProperties properties;
    private final SecretSealer sealer;
    private final ConnectionsKeyCheck keyCheck;
    private final Clock clock;
    private final String version;
    private final Instant startedAt;

    public SystemHealthService(
            AdministratorAccess administrators,
            DatabaseHealthReader database,
            BackupRecordReader backups,
            BackgroundJobs jobs,
            SchemaAtStartup schema,
            HealthProperties properties,
            SecretSealer sealer,
            ConnectionsKeyCheck keyCheck,
            Clock clock,
            @Value("${budgetowl.version}") String version) {
        this.administrators = administrators;
        this.database = database;
        this.backups = backups;
        this.jobs = jobs;
        this.schema = schema;
        this.properties = properties;
        this.sealer = sealer;
        this.keyCheck = keyCheck;
        this.clock = clock;
        this.version = version;
        // Made once, as the application starts: close enough to the process's start, and read
        // from the same clock as everything else, so a test that fixes time sees a sane uptime.
        this.startedAt = clock.instant();
    }

    /**
     * Not transactional itself, on purpose: the backup notes are read first, outside any
     * transaction and with their own timeout, so a stalled file read never holds a pooled
     * connection. Only {@link DatabaseHealthReader#read} opens one.
     */
    public SystemHealthView health(UUID actorId) {
        administrators.requireAdministrator(actorId);

        Instant now = clock.instant();
        BackupRecord backup = backups.read();
        BackupFailure failure = backups.readFailure();
        DatabaseHealthReader.Snapshot snapshot = database.read();
        String chosenZone = snapshot.chosenZone();
        Database db = snapshot.database();
        List<JobStatus> statuses = jobs.statuses();
        return new SystemHealthView(
                now,
                version,
                zoneName(),
                chosenZone != null,
                startedAt,
                schema.schema().orElse(null),
                db,
                // The api runs in its own container and the database's volume is mounted only
                // into the database's. It cannot see that disk, so it says so rather than guess.
                false,
                backup,
                failure.isLatest(backup) ? failure : null,
                statuses,
                warnings(now, backup, failure, statuses),
                new Thresholds(
                        properties.backupStaleAfter().toHours(),
                        properties.diskFreeWarningPercent()),
                sealer.source(),
                keyCheck.warnings());
    }

    /** The clock's zone by its name; the default UTC offset reads as {@code UTC}, not {@code Z}. */
    private String zoneName() {
        String id = clock.getZone().getId();
        return "Z".equals(id) ? "UTC" : id;
    }

    /** Gentle cues, in the order the page lists them. Package-private for its unit test. */
    List<Warning> warnings(
            Instant now, BackupRecord backup, BackupFailure failure, List<JobStatus> statuses) {
        List<Warning> found = new ArrayList<>();
        // First, because it is the one an administrator most needs to hear, and at once: a failed
        // attempt is news the moment it happens, not when the last good backup turns two days old.
        boolean failed = failure.isLatest(backup);
        if (failed) {
            found.add(new Warning(WarningCode.BACKUP_FAILED, null, failure.failedAt()));
        }
        boolean unreadable =
                backup.state() == BackupRecord.State.UNREADABLE
                        || failure.state() == BackupRecord.State.UNREADABLE;
        switch (backup.state()) {
            // No record is explained by the failure, when there is one.
            case NONE -> {
                if (!failed && !unreadable) {
                    found.add(new Warning(WarningCode.NO_BACKUP_RECORD, null));
                }
            }
            case UNREADABLE -> {
                // Said once below, for either note.
            }
            case RECORDED -> {
                if (backup.finishedAt().plus(properties.backupStaleAfter()).isBefore(now)) {
                    found.add(new Warning(WarningCode.BACKUP_OLD, null));
                }
                if (isLow(backup.databaseDisk())) {
                    found.add(new Warning(WarningCode.DATABASE_DISK_LOW, null));
                }
                if (isLow(backup.backupDisk())) {
                    found.add(new Warning(WarningCode.BACKUP_DISK_LOW, null));
                }
            }
        }
        if (unreadable) {
            found.add(new Warning(WarningCode.BACKUP_UNREADABLE, null));
        }
        for (JobStatus job : statuses) {
            if (job.lastResult() == JobResult.FAILED
                    || job.lastResult() == JobResult.PARTLY_FAILED) {
                found.add(new Warning(WarningCode.JOB_FAILED, job.key()));
            } else if (isOverdue(job, now)) {
                found.add(new Warning(WarningCode.JOB_OVERDUE, job.key()));
            }
        }
        return List.copyOf(found);
    }

    private boolean isLow(BackupRecord.Disk disk) {
        return disk != null && disk.freePercent() < properties.diskFreeWarningPercent();
    }

    /**
     * Not finished for well over two intervals: from the last finish, or from the start of a run
     * that has not ended, or — for a job that has never run — from when the server started.
     */
    private boolean isOverdue(JobStatus job, Instant now) {
        Instant from;
        if (job.running()) {
            from = job.lastStartedAt();
        } else if (job.lastFinishedAt() != null) {
            from = job.lastFinishedAt();
        } else {
            from = startedAt;
        }
        return from.plus(job.every().multipliedBy(2)).plus(OVERDUE_GRACE).isBefore(now);
    }
}
