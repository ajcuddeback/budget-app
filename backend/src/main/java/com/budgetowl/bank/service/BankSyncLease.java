package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankLimitException;
import com.budgetowl.bank.domain.CallKind;
import com.budgetowl.bank.domain.ConnectionEvent;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SyncTrigger;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.DomainException;
import com.budgetowl.common.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Claiming the right to sync a connection, and giving it up after a failure (rule 16, control C5).
 * The claim locks the connection row, rechecks its standing, takes a call from the quota and writes
 * a lease, all in one transaction.
 */
@Service
public class BankSyncLease {

    /**
     * How far before the watermark a sync looks again (rule 17). SimpleFIN's guide asks for about 5
     * days; 14 catches a bank that posts late.
     */
    static final Duration OVERLAP = Duration.ofDays(14);

    /**
     * The longest window one request asks for: SimpleFIN answers at most 90 days at a time (rule
     * 17a). Rows from before it are left to a file import.
     */
    static final Duration LONGEST_WINDOW = Duration.ofDays(90);

    private final BankConnectionRepository connections;
    private final BankAccountLinkRepository links;
    private final BankInvestmentLinkRepository investmentLinks;
    private final BankLoanLinkRepository loanLinks;
    private final BankRecords records;
    private final ConnectionGuard guard;
    private final ProviderCallBudget budget;
    private final BankRules rules;
    private final SecretSealer sealer;
    private final Clock clock;

    public BankSyncLease(
            BankConnectionRepository connections,
            BankAccountLinkRepository links,
            BankInvestmentLinkRepository investmentLinks,
            BankLoanLinkRepository loanLinks,
            BankRecords records,
            ConnectionGuard guard,
            ProviderCallBudget budget,
            BankRules rules,
            SecretSealer sealer,
            Clock clock) {
        this.connections = connections;
        this.links = links;
        this.investmentLinks = investmentLinks;
        this.loanLinks = loanLinks;
        this.records = records;
        this.guard = guard;
        this.budget = budget;
        this.rules = rules;
        this.sealer = sealer;
        this.clock = clock;
    }

    /**
     * A plan, or why there is none: {@code refusal} is returned rather than thrown so that what the
     * check itself decided (a suspension, a missing key) is committed.
     */
    record Claim(BankSyncPlan plan, DomainException refusal) {

        static Claim nothing() {
            return new Claim(null, null);
        }

        static Claim refused(DomainException refusal) {
            return new Claim(null, refusal);
        }
    }

    @Transactional
    Claim claim(UUID householdId, UUID connectionId, SyncTrigger trigger, UUID actorId) {
        BankConnection connection = rules.lock(connectionId, householdId);
        // Under the connection's lock, so a sync that starts after the switch goes off asks
        // nothing (ADR-0077). One already running finishes.
        if (!rules.switchedOn()) {
            return Claim.refused(BankRules.switchedOff());
        }
        Instant now = clock.instant();
        if (connection.leaseHeld(now)) {
            return Claim.refused(
                    new ConflictException(
                            ErrorCode.SYNC_IN_PROGRESS, "a sync holds the connection"));
        }
        if (!guard.enforce(connection)) {
            return Claim.refused(BankRules.suspended());
        }
        List<BankAccountLink> own = links.findAllOfConnection(householdId, connectionId);
        // A brokerage tracked as an investment syncs too: its value, never rows (rule 32a); and a
        // loan tracked as a debt, its balance (rule 32b).
        if (own.isEmpty()
                && investmentLinks.findAllOfConnection(householdId, connectionId).isEmpty()
                && loanLinks.findAllOfConnection(householdId, connectionId).isEmpty()) {
            return Claim.nothing();
        }
        Instant waiting = connection.rateLimitedUntil();
        if (waiting != null && waiting.isAfter(now)) {
            // SimpleFIN's own 429, answered earlier: its limit, not ours (rule 15).
            return Claim.refused(BankLimitException.provider(waiting, now));
        }
        Secret credential;
        try {
            credential = sealer.unseal(connection.sealed(), connection.secretContext());
        } catch (UnsealException unreadable) {
            boolean keyMissing = unreadable.reason() == UnsealException.Reason.KEY_UNAVAILABLE;
            connection.unreadable(
                    keyMissing
                            ? ConnectionStatus.KEY_UNAVAILABLE
                            : ConnectionStatus.NEEDS_RECONNECT);
            return keyMissing ? Claim.refused(BankRules.notConfigured()) : Claim.nothing();
        }
        connection.keyReturned();
        Instant countedAt =
                budget.take(
                        householdId,
                        connectionId,
                        connection.createdAt(),
                        CallKind.valueOf(trigger.name()));
        UUID token = connection.claimLease(now);
        UUID runId = UUID.randomUUID();
        records.startRun(runId, householdId, connectionId, trigger.name(), now);
        return new Claim(
                new BankSyncPlan(
                        householdId,
                        connectionId,
                        token,
                        runId,
                        trigger,
                        actorId,
                        credential,
                        window(own, now),
                        now,
                        own.stream()
                                .map(
                                        link ->
                                                new BankSyncPlan.PlannedLink(
                                                        link.id(),
                                                        link.accountId(),
                                                        link.syncFrom()))
                                .toList(),
                        countedAt),
                null);
    }

    /**
     * Records a failed sync. Only the holder of the current lease writes a status, so a stale
     * failure cannot mark a reconnected connection (rule 16).
     *
     * @param failedAs the state to show, or null to leave it (the failure was ours, or a 402)
     * @param failure a class and status, never a message from anywhere; null when ours
     */
    @Transactional
    void fail(BankSyncPlan plan, ConnectionStatus failedAs, String failure) {
        BankConnection connection =
                connections
                        .findByIdAndHouseholdIdForUpdate(plan.connectionId(), plan.householdId())
                        .orElse(null);
        if (connection == null || !connection.holdsLease(plan.leaseToken())) {
            return;
        }
        Instant now = clock.instant();
        if (failedAs == null) {
            connection.attempted(now);
            if (failure != null) {
                connection.attemptFailed(failure);
            }
        } else {
            connection.failed(now, failedAs, failure);
        }
        connection.release();
        records.endRun(plan.householdId(), plan.runId(), "FAILED", 0, 0, 0, 0, now);
        records.event(
                plan.householdId(),
                plan.connectionId(),
                plan.actorId(),
                ConnectionEvent.SYNC_FAILED.name(),
                now,
                0,
                0,
                0,
                0);
    }

    private FetchWindow window(List<BankAccountLink> own, Instant now) {
        Instant end = now.plus(Duration.ofDays(1));
        Instant start = end.minus(Duration.ofDays(1));
        for (BankAccountLink link : own) {
            Instant floor = link.syncFrom().atStartOfDay(clock.getZone()).toInstant();
            Instant cutoff = link.cutoffAt().orElse(floor);
            Instant earliest = cutoff.isAfter(floor) ? cutoff : floor;
            Instant from = link.watermark().map(mark -> mark.minus(OVERLAP)).orElse(earliest);
            Instant wanted = from.isAfter(earliest) ? from : earliest;
            if (wanted.isBefore(start)) {
                start = wanted;
            }
        }
        Instant longest = end.minus(LONGEST_WINDOW);
        return new FetchWindow(start.isBefore(longest) ? longest : start, end);
    }
}
