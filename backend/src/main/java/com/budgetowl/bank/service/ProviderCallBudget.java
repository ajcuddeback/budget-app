package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.CallKind;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The quota (rules 5, 14 and 15, control C19). Counts are rows in the database, so they survive a
 * restart, and each is taken before the call it counts, inside a transaction that holds a lock: the
 * connection's row, or for claims an advisory lock on the household.
 */
@Service
public class ProviderCallBudget {

    static final int CLAIMS_PER_HOUR = 5;
    static final int CALLS_PER_DAY = 12;

    /** Everything but the schedule together; the other four are the schedule's. */
    static final int UNSCHEDULED_PER_DAY = 8;

    static final int SYNC_NOW_PER_DAY = 4;
    static final Duration SYNC_NOW_GAP = Duration.ofMinutes(15);

    private static final Duration DAY = Duration.ofHours(24);
    private static final Duration KEPT = Duration.ofHours(48);
    private static final Duration HOUR = Duration.ofHours(1);

    private final BankRecords records;
    private final Clock clock;

    public ProviderCallBudget(BankRecords records, Clock clock) {
        this.records = records;
        this.clock = clock;
    }

    /** One setup-token claim by the household. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void takeClaim(UUID householdId) {
        records.lockQuota(householdId);
        Instant now = clock.instant();
        List<Instant> recent = records.claimsSince(householdId, now.minus(HOUR));
        if (recent.size() >= CLAIMS_PER_HOUR) {
            throw limited(recent.getFirst().plus(HOUR), now);
        }
        records.forgetCallsBefore(householdId, now.minus(KEPT));
        records.countCall(householdId, null, CallKind.CLAIM.name(), now);
    }

    /** One request on a connection whose row the caller holds locked. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void take(UUID householdId, UUID connectionId, CallKind kind) {
        Instant now = clock.instant();
        BankRecords.Usage used = records.usageSince(householdId, connectionId, now.minus(DAY));
        if (used.total() >= CALLS_PER_DAY) {
            throw limited(used.oldest().plus(DAY), now);
        }
        if (kind != CallKind.SCHEDULE && used.notScheduled() >= UNSCHEDULED_PER_DAY) {
            throw limited(used.oldest().plus(DAY), now);
        }
        if (kind == CallKind.SYNC_NOW) {
            if (used.lastSyncNow() != null && used.lastSyncNow().plus(SYNC_NOW_GAP).isAfter(now)) {
                throw limited(used.lastSyncNow().plus(SYNC_NOW_GAP), now);
            }
            if (used.syncNow() >= SYNC_NOW_PER_DAY) {
                throw limited(used.oldest().plus(DAY), now);
            }
        }
        records.forgetCallsBefore(householdId, now.minus(KEPT));
        records.countCall(householdId, connectionId, kind.name(), now);
    }

    private static RateLimitedException limited(Instant until, Instant now) {
        Duration wait = Duration.between(now, until);
        return new RateLimitedException(
                wait.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : wait);
    }
}
