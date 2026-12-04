package com.budgetowl.transaction.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The one definition of "the bank has had its say" for a transaction a plan item recorded: it is
 * {@code RECONCILED}, or matched to a statement line (an {@code external_id}). Such a row is not
 * the plan item's to delete.
 *
 * <p>The check is made on a row <b>locked and re-read</b>: a managed instance loaded earlier in the
 * transaction (for instance while taking account locks) may predate a reconcile or a bank match
 * that has since committed. Callers lock accounts first, then call here, so the lock order is
 * accounts, then transactions. Joins the caller's transaction.
 */
@Component
public class SettledTransactionGuard {

    private final EntityManager entityManager;

    public SettledTransactionGuard(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Whether the bank has had its say in this row. The single predicate; do not copy it. */
    public static boolean isSettled(Transaction transaction) {
        return transaction.status() == TransactionStatus.RECONCILED
                || transaction.externalId().isPresent();
    }

    /**
     * Locks the row ({@code PESSIMISTIC_WRITE}) and re-reads it, then refuses if it is settled.
     *
     * @throws ConflictException {@code refusal}
     */
    public void lockAndRequireNotSettled(Transaction transaction, ErrorCode refusal) {
        lockAndRequireNotSettled(List.of(transaction), refusal);
    }

    /** As above for several rows, locked in id order. */
    public void lockAndRequireNotSettled(List<Transaction> transactions, ErrorCode refusal) {
        List<Transaction> ordered =
                transactions.stream().sorted(Comparator.comparing(Transaction::id)).toList();
        for (Transaction transaction : ordered) {
            entityManager.refresh(transaction, LockModeType.PESSIMISTIC_WRITE);
        }
        for (Transaction transaction : ordered) {
            if (isSettled(transaction)) {
                throw new ConflictException(
                        refusal,
                        "this transaction is reconciled or matched to a statement; delete it from"
                                + " the ledger yourself");
            }
        }
    }
}
