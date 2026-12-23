package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.SyncTrigger;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.DomainException;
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
 * a key.
 */
@Service
public class BankSyncJob {

    static final Duration INTERVAL = Duration.ofHours(6);

    private static final Logger log = LoggerFactory.getLogger(BankSyncJob.class);

    private final BankRecords records;
    private final ConnectionGuard guard;
    private final BankSyncService sync;
    private final SecretSealer sealer;
    private final Clock clock;

    public BankSyncJob(
            BankRecords records,
            ConnectionGuard guard,
            BankSyncService sync,
            SecretSealer sealer,
            Clock clock) {
        this.records = records;
        this.guard = guard;
        this.sync = sync;
        this.sealer = sealer;
        this.clock = clock;
    }

    public boolean enabled() {
        return sealer.isConfigured();
    }

    public void runDueWork() {
        if (!enabled()) {
            return;
        }
        records.everyConnection()
                .forEach(target -> guard.sweep(target.householdId(), target.connectionId()));
        Instant now = clock.instant();
        for (BankRecords.Target target : records.dueConnections(now.minus(INTERVAL), now)) {
            try {
                sync.run(target.householdId(), target.connectionId(), SyncTrigger.SCHEDULE, null);
            } catch (DomainException refused) {
                log.info(
                        "scheduled bank sync not run connectionId={} code={}",
                        target.connectionId(),
                        refused.errorCode().code());
            } catch (RuntimeException failure) {
                // One connection must not stop the others. The type only: a message could quote a
                // row of somebody's statement.
                log.warn(
                        "scheduled bank sync failed connectionId={} type={}",
                        target.connectionId(),
                        failure.getClass().getSimpleName());
            }
        }
    }
}
