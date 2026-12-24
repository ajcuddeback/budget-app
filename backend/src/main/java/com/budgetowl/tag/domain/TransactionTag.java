package com.budgetowl.tag.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One transaction carrying one tag. Both foreign keys are composite with {@code household_id}, so
 * the pair cannot cross households.
 */
@Entity
@Table(name = "transaction_tags")
@IdClass(TransactionTag.Key.class)
public class TransactionTag implements HouseholdOwned {

    @Id
    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Id
    @Column(name = "tag_id", nullable = false, updatable = false)
    private UUID tagId;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TransactionTag() {
        // Hibernate.
    }

    /** The transaction must already be known to be {@code tag}'s household's. */
    public static TransactionTag of(UUID transactionId, Tag tag) {
        TransactionTag link = new TransactionTag();
        link.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        link.tagId = tag.id();
        link.householdId = tag.householdId();
        return link;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public UUID tagId() {
        return tagId;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    /** The composite key. */
    public record Key(UUID transactionId, UUID tagId) implements Serializable {
        public Key() {
            this(null, null);
        }
    }
}
