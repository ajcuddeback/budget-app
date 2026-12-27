package com.budgetowl.logs.service;

import com.budgetowl.common.AuditLog;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.LogsProperties;
import com.budgetowl.logs.persistence.AdminAuditRepository;
import com.budgetowl.logs.persistence.AppLogRepository;
import com.budgetowl.logs.persistence.LogSettingsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes stored log rows older than the retention days, then the oldest past the row cap
 * (docs/features/logs.md rule 9), in bounded batches; and the logging audit trail's rows once they
 * are a year old (rule 10).
 *
 * <p><b>The audit trail is kept apart.</b> The row cap never evicts a line of {@link AuditLog}, so
 * a flood cannot push out who signed in or downloaded the log; those go with the retention only.
 * And {@code admin_audit_events} is kept {@link #AUDIT_RETENTION}, a fixed rule that no setting
 * changes: the person it records also sets the log's retention.
 *
 * <p><b>Safe with several instances.</b> Each batch is its own short transaction, and the rows it
 * deletes are chosen {@code FOR UPDATE SKIP LOCKED}: two purges running at once take different
 * rows, neither waits for the other, and a row is deleted once. Neither can delete a row the
 * other's cutoff would keep, because both read the same setting.
 */
@Service
public class LogPurge {

    /** This job's key on the wire (System health, ADR-0070). */
    public static final String JOB_KEY = "LOG_PURGE";

    /** How often the scheduler runs it. */
    public static final Duration EVERY = Duration.ofMinutes(5);

    static final int BATCH_SIZE = 1_000;

    /**
     * How long {@code admin_audit_events} keeps a row. Fixed; the table refuses a younger delete.
     */
    public static final Duration AUDIT_RETENTION = Duration.ofDays(365);

    /** A run stops after this many batches and carries on at its next turn. */
    static final int MAXIMUM_BATCHES = 500;

    private static final Logger log = LoggerFactory.getLogger(LogPurge.class);

    /** What one run deleted. */
    public record Purged(long expired, long overCap, long auditExpired) {}

    private final AppLogRepository logs;
    private final AdminAuditRepository audit;
    private final LogSettingsRepository settings;
    private final LogsProperties properties;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final JobRecorder job;

    public LogPurge(
            AppLogRepository logs,
            AdminAuditRepository audit,
            LogSettingsRepository settings,
            LogsProperties properties,
            PlatformTransactionManager transactions,
            Clock clock,
            BackgroundJobs jobs) {
        this.logs = logs;
        this.audit = audit;
        this.settings = settings;
        this.properties = properties;
        this.transaction = new TransactionTemplate(transactions);
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, EVERY);
    }

    public Purged purge() {
        return job.run(this::purgeNow, purged -> JobResult.SUCCEEDED);
    }

    private Purged purgeNow() {
        int days = settings.retention().days();
        Instant now = clock.instant();
        Instant cutoff = now.minus(Duration.ofDays(days));
        long expired = inBatches(() -> logs.deleteOlderThan(cutoff, BATCH_SIZE));
        long overCap = 0;
        long excess = logs.cappedRowCount() - properties.maxRows();
        if (excess > 0) {
            overCap = inBatches(() -> logs.deleteOldestBeyond(properties.maxRows(), BATCH_SIZE));
        }
        Instant auditCutoff = now.minus(AUDIT_RETENTION);
        long auditExpired = inBatches(() -> audit.deleteOlderThan(auditCutoff, BATCH_SIZE));
        if (expired > 0 || overCap > 0 || auditExpired > 0) {
            log.info(
                    "log purge done retentionDays={} expired={} overCap={} maxRows={}"
                            + " auditExpired={}",
                    days,
                    expired,
                    overCap,
                    properties.maxRows(),
                    auditExpired);
        }
        return new Purged(expired, overCap, auditExpired);
    }

    private long inBatches(IntSupplier batch) {
        long total = 0;
        for (int round = 0; round < MAXIMUM_BATCHES; round++) {
            Integer deleted = transaction.execute(status -> batch.getAsInt());
            int count = deleted == null ? 0 : deleted;
            total += count;
            if (count < BATCH_SIZE) {
                break;
            }
        }
        return total;
    }
}
