package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankLimitException;
import com.budgetowl.bank.domain.CallKind;
import com.budgetowl.bank.persistence.BankRecords;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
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

    /**
     * Setting up (rule 15a): for a day after a connection is made, eight more unscheduled requests,
     * so a few retries while linking do not lock a person out. 20 in a day is still under the 24
     * SimpleFIN's guide expects, which it says has leeway for setting up.
     */
    static final Duration SETUP = Duration.ofHours(24);

    static final int SETUP_EXTRA = 8;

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
            throw BankLimitException.ours(recent.getFirst().plus(HOUR), now);
        }
        records.forgetCallsBefore(householdId, now.minus(KEPT));
        records.countCall(householdId, null, CallKind.CLAIM.name(), now);
    }

    /**
     * One request on a connection whose row the caller holds locked.
     *
     * @param connectedAt when the connection was made: its first day has the setup leeway
     * @return when it was counted, for {@link #giveBack}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant take(UUID householdId, UUID connectionId, Instant connectedAt, CallKind kind) {
        Instant now = clock.instant();
        Optional<Instant> blocked = blockedUntil(householdId, connectionId, connectedAt, kind, now);
        if (blocked.isPresent()) {
            throw BankLimitException.ours(blocked.get(), now);
        }
        records.forgetCallsBefore(householdId, now.minus(KEPT));
        records.countCall(householdId, connectionId, kind.name(), now);
        return now;
    }

    /**
     * Gives back a request that never reached the provider (rule 15b): refused by our own checks,
     * or failed at DNS, TCP or TLS before anything was sent. Removes the latest one of that kind
     * counted since {@code countedAt}, and nothing else.
     */
    @Transactional
    public void giveBack(UUID householdId, UUID connectionId, CallKind kind, Instant countedAt) {
        records.uncountCall(householdId, connectionId, kind.name(), countedAt);
    }

    /** When the quota next allows a Sync now, or empty when it does now. Takes nothing. */
    @Transactional(readOnly = true)
    public Optional<Instant> syncNowBlockedUntil(
            UUID householdId, UUID connectionId, Instant connectedAt) {
        return blockedUntil(
                householdId, connectionId, connectedAt, CallKind.SYNC_NOW, clock.instant());
    }

    private static boolean setup(Instant connectedAt, Instant now) {
        return connectedAt != null && connectedAt.plus(SETUP).isAfter(now);
    }

    /** The latest of the limits in the way, so that waiting until then is enough. */
    private Optional<Instant> blockedUntil(
            UUID householdId, UUID connectionId, Instant connectedAt, CallKind kind, Instant now) {
        BankRecords.Usage used = records.usageSince(householdId, connectionId, now.minus(DAY));
        int extra = setup(connectedAt, now) ? SETUP_EXTRA : 0;
        List<Instant> waits = new ArrayList<>(4);
        if (used.total() >= CALLS_PER_DAY + extra) {
            waits.add(used.oldest().plus(DAY));
        }
        if (kind != CallKind.SCHEDULE && used.notScheduled() >= UNSCHEDULED_PER_DAY + extra) {
            waits.add(used.oldestNotScheduled().plus(DAY));
        }
        if (kind == CallKind.SYNC_NOW) {
            if (used.lastSyncNow() != null && used.lastSyncNow().plus(SYNC_NOW_GAP).isAfter(now)) {
                waits.add(used.lastSyncNow().plus(SYNC_NOW_GAP));
            }
            if (used.syncNow() >= SYNC_NOW_PER_DAY) {
                waits.add(used.oldestSyncNow().plus(DAY));
            }
        }
        return waits.stream().max(Comparator.naturalOrder());
    }
}
