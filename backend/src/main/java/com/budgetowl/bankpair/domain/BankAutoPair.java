package com.budgetowl.bankpair.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * Two synced rows the matcher paired into a transfer, or the person chose from "Which account paid
 * this?" ({@code bank_auto_pairs}, V90; ADR-0082). It is what the notice and its Undo act on, and
 * it is the refusal memory: two rows ever paired this way are never paired automatically again,
 * however the pair later came apart.
 */
@Entity
@Table(name = "bank_auto_pairs")
public class BankAutoPair implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transfer_group_id", nullable = false, updatable = false)
    private UUID transferGroupId;

    @Column(name = "out_transaction_id", nullable = false, updatable = false)
    private UUID outTransactionId;

    @Column(name = "in_transaction_id", nullable = false, updatable = false)
    private UUID inTransactionId;

    @Column(name = "chosen", nullable = false, updatable = false)
    private boolean chosen;

    @Column(name = "dismissed_at")
    private Instant dismissedAt;

    @Column(name = "undone_at")
    private Instant undoneAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BankAutoPair() {
        // Hibernate.
    }

    /**
     * @param chosen true when the person chose it from a question; false when the matcher did
     */
    public static BankAutoPair of(
            UUID householdId,
            UUID transferGroupId,
            UUID outTransactionId,
            UUID inTransactionId,
            boolean chosen) {
        BankAutoPair pair = new BankAutoPair();
        pair.householdId = Objects.requireNonNull(householdId, "householdId");
        pair.transferGroupId = Objects.requireNonNull(transferGroupId, "transferGroupId");
        pair.outTransactionId = Objects.requireNonNull(outTransactionId, "outTransactionId");
        pair.inTransactionId = Objects.requireNonNull(inTransactionId, "inTransactionId");
        if (outTransactionId.equals(inTransactionId)) {
            throw new IllegalArgumentException("a pair is two rows");
        }
        pair.chosen = chosen;
        return pair;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transferGroupId() {
        return transferGroupId;
    }

    public UUID outTransactionId() {
        return outTransactionId;
    }

    public UUID inTransactionId() {
        return inTransactionId;
    }

    public boolean chosen() {
        return chosen;
    }

    public Optional<Instant> dismissedAt() {
        return Optional.ofNullable(dismissedAt);
    }

    public Optional<Instant> undoneAt() {
        return Optional.ofNullable(undoneAt);
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** The notice is hidden. Once only: the first time stands. */
    public void dismiss(Instant at) {
        if (dismissedAt == null) {
            dismissedAt = Objects.requireNonNull(at, "at");
        }
    }

    /** Undone: the rows are ordinary again, and this pair is remembered as refused. */
    public void undo(Instant at) {
        if (undoneAt == null) {
            undoneAt = Objects.requireNonNull(at, "at");
        }
    }

    @Override
    public String toString() {
        return "BankAutoPair[id=" + id + "]";
    }
}
