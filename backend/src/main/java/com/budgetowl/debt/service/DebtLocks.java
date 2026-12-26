package com.budgetowl.debt.service;

import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.persistence.DebtPlannedExtraRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The row locks every write to a debt's payments takes (ADR-0043, docs/features/debt-plan.md, The
 * split, rule 5). One place, so every writer locks the same way.
 *
 * <ul>
 *   <li><b>One debt:</b> {@link #lock}. A payment's split reads the debt's balance and whether its
 *       month's interest is already booked, then writes a row that changes both; two writers at
 *       once would both read the month as unbooked.
 *   <li><b>Several debts:</b> {@link #lockInOrder}, in one global order, so two transactions taking
 *       the same debts can only wait for each other, never deadlock.
 *   <li><b>Fresh state.</b> The row is locked by id, {@code SELECT … FOR UPDATE}, and the entity is
 *       then <em>refreshed</em>: an entity query returns what the transaction already loaded
 *       exactly as it was loaded, so a check-in completion that read its debts before locking them
 *       would decide against a paid-off flag or an anchor from before the wait.
 *   <li><b>Gone while waiting.</b> A debt deleted by the transaction it waited for locks no row.
 *       That is {@code 404} for one debt and a skip for several, never the {@code
 *       EntityNotFoundException} a refresh of a vanished row throws, which also marks the whole
 *       transaction for rollback and surfaces as a {@code 500}.
 *   <li><b>Bounded waits.</b> {@link #LOCK_TIMEOUT} at most, so a transaction that hangs holding a
 *       debt cannot block it forever. Running out is {@code CannotAcquireLockException}, which the
 *       API answers with a retryable {@code 409 record-busy}.
 * </ul>
 *
 * <p>Every look-up goes through the household first, as everywhere (ADR-0017): a debt that is not
 * this household's is never locked, refreshed or returned.
 */
@Component
public class DebtLocks {

    /** How long a writer waits for a debt another transaction holds, in PostgreSQL's syntax. */
    static final String LOCK_TIMEOUT = "3s";

    private final DebtRepository debts;
    private final DebtPlannedExtraRepository plannedExtras;
    private final EntityManager entityManager;

    public DebtLocks(
            DebtRepository debts,
            DebtPlannedExtraRepository plannedExtras,
            EntityManager entityManager) {
        this.debts = debts;
        this.plannedExtras = plannedExtras;
        this.entityManager = entityManager;
    }

    /**
     * The household's planned extra, locked {@code FOR UPDATE} until the transaction ends, with its
     * state read after the lock was granted (ADR-0057).
     *
     * <p>What makes the rule "the parts linked to one row never sum above its amount" true under
     * concurrency. A debt's own lock is not enough: a Let-the-plan-decide row takes payments to any
     * debt, so two payments to two debts can link to it at once. Taken <b>after</b> the debt's
     * lock, always, so two writers can only wait for each other. Gone while waiting is a {@code
     * 404}, as for a debt.
     *
     * @throws NotFoundException if it is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DebtPlannedExtra lockPlannedExtra(UUID plannedExtraId, UUID householdId) {
        boundTheWait();
        List<?> locked =
                entityManager
                        .createNativeQuery(
                                "SELECT id FROM debt_planned_extras WHERE id = :id"
                                        + " AND household_id = :household FOR UPDATE")
                        .setParameter("id", plannedExtraId)
                        .setParameter("household", householdId)
                        .getResultList();
        if (locked.isEmpty()) {
            throw new NotFoundException("no such planned extra");
        }
        DebtPlannedExtra extra =
                plannedExtras
                        .findOne(householdId, plannedExtraId)
                        .orElseThrow(() -> new NotFoundException("no such planned extra"));
        entityManager.refresh(extra);
        return extra;
    }

    /**
     * The household's debt, locked {@code FOR UPDATE} until the transaction ends, with its state
     * read after the lock was granted.
     *
     * @throws NotFoundException if it is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Debt lock(UUID debtId, UUID householdId) {
        boundTheWait();
        return lockedFresh(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }

    /**
     * Every one of {@code debtIds} that is this household's, locked and refreshed in {@link
     * #lockOrder}. A debt that is not the household's, or no longer exists, is skipped: the write
     * that names it answers for it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockInOrder(UUID householdId, Collection<UUID> debtIds) {
        boundTheWait();
        for (UUID debtId : lockOrder(debtIds)) {
            lockedFresh(debtId, householdId);
        }
    }

    /**
     * A payment of a debt this transaction holds the lock of, read again as committed. A payment
     * read before its debt's lock (to learn which rows to lock first) stays in the persistence
     * context as it was then, and every later query hands that instance back: an edit that
     * committed while this transaction waited for the debt would be invisible, and the write would
     * act on what the payment no longer is, or fail its version check. Under the debt's lock the
     * payment cannot change or go again before this transaction ends.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public DebtPayment readAgain(DebtPayment payment) {
        entityManager.refresh(payment);
        return payment;
    }

    /**
     * Bounds this transaction's lock waits from here on: {@link #LOCK_TIMEOUT}. For the other
     * writers that take debt rows without these methods — your own order's updates, a debt's delete
     * — so no write to a debt can wait unbounded.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void boundWaits() {
        boundTheWait();
    }

    /**
     * Locks the household's row by id, then reads the entity fresh. Empty when there is no such
     * row, including one deleted by the transaction this one waited for: PostgreSQL re-checks a row
     * it waited on and returns nothing when it has gone.
     */
    private Optional<Debt> lockedFresh(UUID debtId, UUID householdId) {
        List<?> locked =
                entityManager
                        .createNativeQuery(
                                "SELECT id FROM debts WHERE id = :id AND household_id = :household"
                                        + " FOR UPDATE")
                        .setParameter("id", debtId)
                        .setParameter("household", householdId)
                        .getResultList();
        if (locked.isEmpty()) {
            return Optional.empty();
        }
        // Held now, so it cannot vanish before the refresh; refreshed, so it is as committed.
        Optional<Debt> debt = debts.findByIdAndHouseholdId(debtId, householdId);
        debt.ifPresent(entityManager::refresh);
        return debt;
    }

    /**
     * The one order debt rows are locked in when more than one is: by the id's text, which is also
     * PostgreSQL's order for a {@code uuid}. Distinct, so a debt named twice is locked once.
     */
    public static List<UUID> lockOrder(Collection<UUID> debtIds) {
        return debtIds.stream().distinct().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    /**
     * {@code SET LOCAL lock_timeout}: for the rest of this transaction only, and gone at commit or
     * rollback. Set before each lock so a writer that locks more than once is bounded every time.
     */
    private void boundTheWait() {
        entityManager
                .createNativeQuery("SET LOCAL lock_timeout = '" + LOCK_TIMEOUT + "'")
                .executeUpdate();
    }
}
