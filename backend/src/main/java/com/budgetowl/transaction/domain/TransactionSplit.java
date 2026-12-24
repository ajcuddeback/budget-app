package com.budgetowl.transaction.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One line of a split transaction (#96): part of its amount, filed under a category.
 *
 * <p>Lines label money; they never move it. The account's balance is the transaction's amount, and
 * the lines add up to it exactly, which {@code TransactionSplits} checks and {@code
 * tg_transaction_splits_add_up} (V84) holds at commit. A line is never edited in place: a new split
 * replaces all of them, so there is no setter.
 */
@Entity
@Table(name = "transaction_splits")
public class TransactionSplit implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "position", nullable = false, updatable = false)
    private short position;

    /** {@code null} is "Needs a category", as on a transaction. */
    @Column(name = "category_id", updatable = false)
    private UUID categoryId;

    /** {@code NUMERIC(19,4)}, with the transaction's sign. */
    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TransactionSplit() {
        // Hibernate.
    }

    /** A line of {@code transaction}; the caller has already checked the whole split. */
    public static TransactionSplit of(
            Transaction transaction, int position, UUID categoryId, BigDecimal amount) {
        TransactionSplit line = new TransactionSplit();
        line.householdId = transaction.householdId();
        line.transactionId = transaction.id();
        line.position = (short) position;
        line.categoryId = categoryId;
        line.amount = amount;
        return line;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public int position() {
        return position;
    }

    public Optional<UUID> categoryId() {
        return Optional.ofNullable(categoryId);
    }

    public BigDecimal amount() {
        return amount;
    }
}
