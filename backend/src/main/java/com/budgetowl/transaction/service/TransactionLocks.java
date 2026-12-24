package com.budgetowl.transaction.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The one order transaction rows are locked in when more than one is: Java's {@link UUID} order,
 * which pairing and a check-in lock their rows in too ({@code TransactionLockOrderTest}). Where a
 * writer locks accounts as well, it takes them first, in the same order: a transfer's cards, a
 * check-in's accounts and an import's own account with its cards (that test), and a bank sync's
 * linked accounts ({@code BankLockOrderTest}). Two writers that each take the same rows in their
 * own order can each wait on the other, and PostgreSQL then aborts one of them (#149).
 */
public final class TransactionLocks {

    private TransactionLocks() {}

    /**
     * Locks each of these rows {@code FOR UPDATE}, in UUID order. A row that is not this
     * household's, or no longer exists, is skipped.
     *
     * @return the ids that were found and are now held
     */
    public static Set<UUID> lockInOrder(
            TransactionRepository transactions, UUID householdId, Collection<UUID> ids) {
        Set<UUID> held = new HashSet<>();
        for (UUID id : new TreeSet<>(ids)) {
            if (transactions.findByIdAndHouseholdIdForUpdate(id, householdId).isPresent()) {
                held.add(id);
            }
        }
        return held;
    }

    /**
     * Locks one movement's rows: the named row and, when it is a transfer leg, the other leg too.
     *
     * <p>To lock in order the legs must be known first, so the row is read, its legs are locked,
     * then its transfer group is read again from the database. A pairing or an unpairing that
     * landed between the read and the lock is a {@code 409 stale-version}: the person tries again
     * and sees it. Ids only, because a row read before its lock may be out of date.
     *
     * @return the movement's ids, the named row's first
     * @throws NotFoundException if the row is not this household's
     * @throws ConflictException {@code stale-version} if it joined or left a transfer meanwhile
     */
    public static List<UUID> lockMovement(
            TransactionRepository transactions, UUID householdId, UUID transactionId) {
        Transaction named =
                transactions
                        .findByIdAndHouseholdId(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        Optional<UUID> group = named.transferGroupId();
        SortedSet<UUID> rows = new TreeSet<>();
        rows.add(transactionId);
        group.ifPresent(
                id ->
                        transactions
                                .findTransferLegs(householdId, id)
                                .forEach(leg -> rows.add(leg.id())));
        if (!lockInOrder(transactions, householdId, rows).contains(transactionId)) {
            throw new NotFoundException("no such transaction");
        }
        if (!transactions.findTransferGroupIdOf(transactionId, householdId).equals(group)) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION,
                    "this transaction joined or left a transfer meanwhile");
        }
        List<UUID> movement = new ArrayList<>(rows.size());
        movement.add(transactionId);
        rows.stream().filter(row -> !row.equals(transactionId)).forEach(movement::add);
        return List.copyOf(movement);
    }
}
