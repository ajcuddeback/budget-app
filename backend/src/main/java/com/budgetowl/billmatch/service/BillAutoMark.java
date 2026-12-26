package com.budgetowl.billmatch.service;

import com.budgetowl.bank.service.BankRowsWritten;
import com.budgetowl.billmatch.domain.StatementMatch.Names;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.service.TransactionsCreated;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Decides new rows by their statement names (ADR-0083): after each bank sync writes rows, and after
 * a row is typed or a file import writes plain rows.
 *
 * <p><b>After the writer has committed, in a transaction of its own per row</b>, as the charge
 * rules' auto-attach does: whatever goes wrong with one row is undone with that row's own work,
 * logged by class only, and skipped. It can never fail, or roll back, a sync or a save. It runs
 * before that auto-attach ({@link Order}), so a row both could settle is marked here, once, and
 * listed with its Undo.
 *
 * <p><b>Who it acts as.</b> A typed or imported row: the member who wrote it, recorded as theirs. A
 * synced row has no member behind it: it is checked as the household's first owner, through the
 * same role checks a person passes, and recorded as Budget Owl's own ({@code decided_by} null).
 */
@Service
public class BillAutoMark {

    private static final Logger log = LoggerFactory.getLogger(BillAutoMark.class);

    /** A sync writes at most this many rows a link a run; more are left for a person. */
    static final int MAXIMUM_ROWS = 2_000;

    private final MembershipService memberships;
    private final BillMatchDecider decider;
    private final TransactionTemplate own;

    public BillAutoMark(
            MembershipService memberships,
            BillMatchDecider decider,
            PlatformTransactionManager transactionManager) {
        this.memberships = memberships;
        this.decider = decider;
        this.own = new TransactionTemplate(transactionManager);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Never throws. */
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCreated(TransactionsCreated event) {
        run(event.householdId(), event.actorId(), event.transactionIds(), event.actorId());
    }

    /**
     * Never throws. A sync's own rows wait for {@link #afterPairing} (#176, G4): the sync pairs
     * them first, so a card payment's bank side is the card's before any bill can claim it.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSynced(BankRowsWritten event) {
        if (event.pairingFollows()) {
            return;
        }
        decideSynced(event.householdId(), event.transactionIds());
    }

    /**
     * A sync's rows, once the sync has paired what pairs (#176, G4): the declared order of the
     * automations after a sync is <b>pairing, then the bill matcher</b>. A row pairing took is a
     * transfer and the matcher leaves it. Never throws.
     */
    public void afterPairing(UUID householdId, List<UUID> transactionIds) {
        decideSynced(householdId, transactionIds);
    }

    private void decideSynced(UUID householdId, List<UUID> transactionIds) {
        BankRowsWritten event = new BankRowsWritten(householdId, transactionIds);
        UUID owner;
        try {
            owner = own.execute(status -> memberships.firstOwner(event.householdId()).orElse(null));
        } catch (RuntimeException failed) { // NOPMD - by design: a match must never fail a sync
            log.warn(
                    "bill match skipped householdId={} cause={}",
                    event.householdId(),
                    failed.getClass().getSimpleName());
            return;
        }
        if (owner != null) {
            // Checked as the first owner; recorded as Budget Owl's own decision (decided_by null).
            run(event.householdId(), owner, event.transactionIds(), null);
        }
    }

    private void run(UUID householdId, UUID actorId, List<UUID> transactionIds, UUID decidedBy) {
        if (actorId == null || transactionIds.isEmpty()) {
            return;
        }
        Names names;
        try {
            names =
                    own.execute(
                            status -> {
                                Household household = household(actorId, householdId);
                                return household == null ? null : decider.names(householdId);
                            });
        } catch (RuntimeException failed) { // NOPMD - by design: a match must never fail a save
            log.warn(
                    "bill match skipped householdId={} cause={}",
                    householdId,
                    failed.getClass().getSimpleName());
            return;
        }
        if (names == null || names.billOfName().isEmpty()) {
            return;
        }
        for (UUID transactionId : transactionIds.stream().limit(MAXIMUM_ROWS).toList()) {
            try {
                own.executeWithoutResult(
                        status -> {
                            Household household = household(actorId, householdId);
                            if (household != null) {
                                decider.decide(actorId, household, transactionId, names, decidedBy);
                            }
                        });
            } catch (RuntimeException failed) { // NOPMD - by design: a match must never fail a save
                // Class only: a message can carry a row of somebody's statement.
                log.warn(
                        "bill match skipped householdId={} transactionId={} cause={}",
                        householdId,
                        transactionId,
                        failed.getClass().getSimpleName());
            }
        }
    }

    /** The household, when the actor may still write in it; otherwise null. */
    private Household household(UUID actorId, UUID householdId) {
        HouseholdMember member = memberships.find(actorId).orElse(null);
        if (member == null
                || !member.role().canWrite()
                || !member.household().id().equals(householdId)) {
            return null;
        }
        return member.household();
    }
}
