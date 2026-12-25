package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.SyncTrigger;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.DomainException;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * What the scheduler runs (rule 13): suspend what may no longer be used, then sync each connection
 * with links whose last attempt is six hours old. A system actor: each household comes from the
 * connection's own row (control C2). With no connection it does nothing, and it never runs without
 * a key or with the administrator's switch off (ADR-0077): then each pass is recorded as {@link
 * JobResult#SKIPPED}, which System health shows as Off (ADR-0070).
 */
@Service
public class BankSyncJob {

    static final Duration INTERVAL = Duration.ofHours(6);

    /** This job's key on the wire (System health, ADR-0070). */
    public static final String JOB_KEY = "BANK_SYNC";

    /**
     * How often the scheduler looks for a connection that is due. Not how often one syncs: that is
     * {@link #INTERVAL}.
     */
    public static final Duration EVERY = Duration.ofMinutes(10);

    private static final Logger log = LoggerFactory.getLogger(BankSyncJob.class);

    private final BankRecords records;
    private final ConnectionGuard guard;
    private final BankSyncService sync;
    private final SecretSealer sealer;
    private final BankRules rules;
    private final Clock clock;

    /** The run record System health reads (ADR-0070). */
    private final JobRecorder job;

    public BankSyncJob(
            BankRecords records,
            ConnectionGuard guard,
            BankSyncService sync,
            SecretSealer sealer,
            BankRules rules,
            Clock clock,
            BackgroundJobs jobs) {
        this.records = records;
        this.guard = guard;
        this.sync = sync;
        this.sealer = sealer;
        this.rules = rules;
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, EVERY);
    }

    /** A key, and the administrator's switch on (ADR-0077). */
    public boolean enabled() {
        return sealer.isConfigured() && rules.switchedOn();
    }

    public void runDueWork() {
        job.run(this::syncDue, Pass::result);
    }

    /**
     * What one pass did. A connection the provider failed (down, refusing, rate limiting) or that
     * threw counts as failed, as an unreachable metal price does; a refusal such as a sync already
     * running or a paused connection is not a failure of the job, and counts as neither.
     */
    record Pass(boolean enabled, int synced, int failed) {

        JobResult result() {
            if (!enabled) {
                return JobResult.SKIPPED;
            }
            if (failed == 0) {
                return JobResult.SUCCEEDED;
            }
            return synced == 0 ? JobResult.FAILED : JobResult.PARTLY_FAILED;
        }
    }

    private Pass syncDue() {
        if (!enabled()) {
            return new Pass(false, 0, 0);
        }
        records.everyConnection()
                .forEach(target -> guard.sweep(target.householdId(), target.connectionId()));
        Instant now = clock.instant();
        int synced = 0;
        int failed = 0;
        for (BankRecords.Target target : records.dueConnections(now.minus(INTERVAL), now)) {
            try {
                ConnectionStatus failedAs =
                        sync.run(
                                target.householdId(),
                                target.connectionId(),
                                SyncTrigger.SCHEDULE,
                                null);
                if (failedAs == null) {
                    synced++;
                } else {
                    failed++;
                }
            } catch (DomainException refused) {
                log.info(
                        "scheduled bank sync not run connectionId={} code={}",
                        target.connectionId(),
                        refused.errorCode().code());
            } catch (RuntimeException failure) {
                failed++;
                // One connection must not stop the others. The type only: a message could quote a
                // row of somebody's statement.
                log.warn(
                        "scheduled bank sync failed connectionId={} type={}",
                        target.connectionId(),
                        failure.getClass().getSimpleName());
            }
        }
        return new Pass(true, synced, failed);
    }
}
