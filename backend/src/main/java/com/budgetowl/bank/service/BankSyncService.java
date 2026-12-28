package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.CallKind;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderUnavailableException;
import com.budgetowl.bank.domain.SyncTrigger;
import com.budgetowl.bankpair.service.BankPairService;
import com.budgetowl.billmatch.service.BillAutoMark;
import com.budgetowl.common.DomainException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.logs.domain.CorrelationIds;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One sync: claim, ask the bank with no transaction open, write (rules 13 to 16). One sync is one
 * request.
 */
@Service
public class BankSyncService {

    private static final Logger log = LoggerFactory.getLogger(BankSyncService.class);

    private final MembershipService memberships;
    private final BankSyncLease lease;
    private final BankSyncWriter writer;
    private final BankRules rules;
    private final ConnectionViews views;
    private final BankDataProvider provider;
    private final ProviderCallBudget budget;
    private final TransactionTemplate transaction;
    private final BankPairService pairs;
    private final BillAutoMark billMarks;

    public BankSyncService(
            MembershipService memberships,
            BankSyncLease lease,
            BankSyncWriter writer,
            BankRules rules,
            ConnectionViews views,
            BankDataProvider provider,
            ProviderCallBudget budget,
            PlatformTransactionManager transactions,
            BankPairService pairs,
            BillAutoMark billMarks) {
        this.billMarks = billMarks;
        this.memberships = memberships;
        this.lease = lease;
        this.writer = writer;
        this.rules = rules;
        this.views = views;
        this.provider = provider;
        this.budget = budget;
        this.transaction = new TransactionTemplate(transactions);
        this.pairs = pairs;
    }

    /** "Sync now", by an owner or a member (rules 4 and 14). */
    public BankViews.Connection syncNow(UUID actorId, UUID connectionId) {
        UUID householdId =
                transaction.execute(
                        s -> {
                            UUID household =
                                    memberships.requireWriteAccess(actorId).household().id();
                            rules.require(connectionId, household);
                            rules.requireSwitchedOn();
                            return household;
                        });
        ProviderException failed =
                attempt(householdId, connectionId, SyncTrigger.SYNC_NOW, actorId);
        // A refusal or a rate limit is the connection's new state, answered with it; a bank that
        // gave nothing usable says how (rule 33a).
        if (failed != null && statusFor(failed) == ConnectionStatus.PROVIDER_DOWN) {
            throw new ProviderUnavailableException(ProviderFailures.of(failed));
        }
        return transaction.execute(
                s -> views.view(rules.require(connectionId, householdId), actorId));
    }

    /** The first sync after links are saved. A refusal waits for the schedule. */
    void afterLinksSaved(UUID householdId, UUID connectionId, UUID actorId) {
        try {
            run(householdId, connectionId, SyncTrigger.LINKS_SAVED, actorId);
        } catch (DomainException refused) {
            log.info(
                    "bank sync after linking not run connectionId={} code={}",
                    connectionId,
                    refused.errorCode().code());
        } catch (RuntimeException failure) {
            // The links are saved either way. The type only: a message could quote a bank row.
            log.warn(
                    "bank sync after linking failed connectionId={} type={}",
                    connectionId,
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * @return the state the provider's failure left, or null when nothing failed
     */
    ConnectionStatus run(UUID householdId, UUID connectionId, SyncTrigger trigger, UUID actorId) {
        ProviderException failed = attempt(householdId, connectionId, trigger, actorId);
        return failed == null ? null : statusFor(failed);
    }

    /**
     * @return the provider's failure, or null when nothing failed
     */
    private ProviderException attempt(
            UUID householdId, UUID connectionId, SyncTrigger trigger, UUID actorId) {
        BankSyncLease.Claim claim = lease.claim(householdId, connectionId, trigger, actorId);
        if (claim.refusal() != null) {
            throw claim.refusal();
        }
        BankSyncPlan plan = claim.plan();
        if (plan == null) {
            return null;
        }
        boolean finished = false;
        // Every line of this sync names its household in Admin → Logs (docs/features/logs.md).
        MDC.put(CorrelationIds.HOUSEHOLD_MDC_KEY, householdId.toString());
        try {
            ProviderAccounts answer = provider.fetchAccounts(plan.credential(), plan.window());
            List<UUID> written = writer.write(plan, answer);
            finished = true;
            // The declared order after a sync (#176, G4): pair transfers and card payments first,
            // then let the bill matcher decide what is left, so it never claims a card payment's
            // bank side before the card's own row is found.
            matchAfter(householdId, connectionId, actorId);
            billMarks.afterPairing(householdId, written);
            return null;
        } catch (ProviderException failure) {
            ProviderFailures.warn(ProviderFailures.Call.SYNC, provider.id(), connectionId, failure);
            if (!ProviderFailures.reachedProvider(failure)) {
                // Nothing was sent, so SimpleFIN counted nothing; neither do we (rule 15b).
                budget.giveBack(
                        householdId,
                        connectionId,
                        CallKind.valueOf(trigger.name()),
                        plan.countedAt());
            }
            lease.fail(
                    plan,
                    ProviderFailures.leavesState(failure) ? null : statusFor(failure),
                    ProviderFailures.reason(failure));
            finished = true;
            return failure;
        } finally {
            if (!finished) {
                // Ours, not the provider's: give the lease back and leave the state as it was.
                lease.fail(plan, null, null);
            }
            MDC.remove(CorrelationIds.HOUSEHOLD_MDC_KEY);
        }
    }

    /**
     * Card payments and transfers between linked accounts, matched once the sync's rows are in
     * (ADR-0082). Its own transactions: a failure here is logged and never undoes the sync.
     */
    private void matchAfter(UUID householdId, UUID connectionId, UUID actorId) {
        try {
            pairs.afterSync(householdId, connectionId, actorId);
        } catch (RuntimeException failure) {
            log.warn(
                    "bank pairing after sync failed connectionId={} type={}",
                    connectionId,
                    failure.getClass().getSimpleName());
        }
    }

    static ConnectionStatus statusFor(ProviderException failure) {
        return switch (failure.kind()) {
            case NEEDS_RECONNECT -> ConnectionStatus.NEEDS_RECONNECT;
            case RATE_LIMITED -> ConnectionStatus.RATE_LIMITED;
            default -> ConnectionStatus.PROVIDER_DOWN;
        };
    }
}
