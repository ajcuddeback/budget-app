package com.budgetowl.goal.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Locks one movement's rows before a contribution is attached to it (#149): the named row and, when
 * it is a transfer leg, the other leg too.
 *
 * <p>Both legs are locked in Java's {@link UUID} order, the order transfer pairing, a sync and a
 * check-in lock their rows in ({@code BankLockOrderTest}). Locking the named leg first and the
 * other second would let an attach and a pairing on the same transfer each wait on the other, and
 * PostgreSQL would abort one of them.
 *
 * <p>To lock in order the legs must be known first, so the row is read, then its legs are locked,
 * then its transfer group is read again from the database. A pairing or an unpairing that landed
 * between the read and the lock is a {@code 409 stale-version}: the person tries again and sees it.
 */
public final class TransferLegLocks {

    private TransferLegLocks() {}

    /**
     * The named row, with every row of its movement locked {@code FOR UPDATE}.
     *
     * @return the named row and the ids of its movement, the named row's first
     * @throws NotFoundException if the row is not this household's
     * @throws ConflictException {@code stale-version} if it joined or left a transfer meanwhile
     */
    public static Movement lock(
            TransactionRepository transactions, UUID householdId, UUID transactionId) {
        Transaction named =
                transactions
                        .findByIdAndHouseholdId(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        Optional<UUID> group = named.transferGroupId();
        SortedSet<UUID> rows = new TreeSet<>();
        rows.add(named.id());
        group.ifPresent(
                id ->
                        transactions
                                .findTransferLegs(householdId, id)
                                .forEach(leg -> rows.add(leg.id())));
        for (UUID row : rows) {
            if (transactions.findByIdAndHouseholdIdForUpdate(row, householdId).isEmpty()
                    && row.equals(named.id())) {
                throw new NotFoundException("no such transaction");
            }
        }
        if (!transactions.findTransferGroupIdOf(named.id(), householdId).equals(group)) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION,
                    "this transaction joined or left a transfer meanwhile");
        }
        List<UUID> movement = new ArrayList<>();
        movement.add(named.id());
        rows.stream().filter(row -> !row.equals(named.id())).forEach(movement::add);
        return new Movement(named, List.copyOf(movement));
    }

    /** A locked row and the ids of the movement it is part of, its own first. */
    public record Movement(Transaction named, List<UUID> rowIds) {}
}
