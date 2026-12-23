package com.budgetowl.bankmatch.service;

import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The rows an action's tokens named, verified and locked. Each leg of the action takes the one in
 * its account with its signed amount; a row is used once, and every row must be used.
 */
public final class ClaimedRows {

    private final List<Transaction> left;

    ClaimedRows(List<Transaction> rows) {
        this.left = new ArrayList<>(rows);
    }

    /** No tokens: every leg records, as before rule 30. */
    public static ClaimedRows none() {
        return new ClaimedRows(List.of());
    }

    /** The row for this leg, or empty when the leg records a new one. */
    public Optional<Transaction> take(UUID accountId, BigDecimal signed) {
        for (int i = 0; i < left.size(); i++) {
            Transaction row = left.get(i);
            if (row.accountId().equals(accountId) && row.amount().compareTo(signed) == 0) {
                return Optional.of(left.remove(i));
            }
        }
        return Optional.empty();
    }

    /**
     * A token that fitted no leg is a client acting on an offer that no longer matches what it
     * sends; recording a new row beside the bank's would count the money twice.
     *
     * @throws com.budgetowl.common.ConflictException {@code bank-match-stale}
     */
    public void requireAllUsed() {
        if (!left.isEmpty()) {
            throw BankMatchTokens.stale();
        }
    }
}
