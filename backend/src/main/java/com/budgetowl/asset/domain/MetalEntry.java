package com.budgetowl.asset.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A dated Bought or Sold entry of a metal holding (V53, docs/features/assets.md). It carries a date
 * and a quantity in the holding's unit and, since V59, <b>optionally</b> what was paid or received
 * and the ledger transaction it recorded (#103). An entry from before has neither.
 *
 * <p>An entry is never edited. A wrong one is deleted and entered again, so the rule that a holding
 * never goes below zero is checked in one place, when an entry is added or removed.
 */
@Entity
@Table(name = "metal_entries")
public class MetalEntry implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private MetalEntryKind kind;

    @Column(name = "entry_date", nullable = false, updatable = false)
    private LocalDate entryDate;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Column(name = "amount")
    private BigDecimal amount;

    @Column(name = "transaction_id", updatable = false)
    private UUID transactionId;

    @Column(name = "opening", nullable = false, updatable = false)
    private boolean opening;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MetalEntry() {
        // Hibernate, and of().
    }

    /**
     * @param quantity above zero, at most six decimals, below {@link Asset#MAXIMUM_QUANTITY}
     * @throws IllegalArgumentException for anything else
     */
    public static MetalEntry of(
            Asset asset, MetalEntryKind kind, LocalDate date, BigDecimal quantity) {
        Objects.requireNonNull(asset, "asset");
        if (quantity == null
                || quantity.signum() <= 0
                || quantity.compareTo(Asset.MAXIMUM_QUANTITY) >= 0
                || quantity.stripTrailingZeros().scale() > 6) {
            throw new IllegalArgumentException("a quantity is above zero, with at most 6 decimals");
        }
        MetalEntry entry = new MetalEntry();
        entry.householdId = asset.householdId();
        entry.assetId = Objects.requireNonNull(asset.id(), "a saved asset");
        entry.kind = Objects.requireNonNull(kind, "kind");
        entry.entryDate = Objects.requireNonNull(date, "date");
        entry.quantity = quantity.setScale(6, RoundingMode.UNNECESSARY);
        return entry;
    }

    /**
     * What was paid or received for the whole entry, in the holding's currency. Not negative.
     *
     * @throws IllegalStateException once the entry has been saved: an entry is never edited
     */
    public MetalEntry priced(BigDecimal newAmount) {
        if (id != null) {
            throw new IllegalStateException("an entry is never edited");
        }
        if (newAmount == null || newAmount.signum() < 0 || newAmount.scale() > 4) {
            throw new IllegalArgumentException(
                    "an amount is not negative, with at most 4 decimals");
        }
        this.amount = newAmount;
        return this;
    }

    /**
     * Says what was paid for the entry a holding was created with, long after the fact (#103): an
     * amount only, with no account and no transaction, because the money left long ago.
     *
     * @throws IllegalStateException for any entry but the opening one
     */
    public void pricedAfterTheFact(BigDecimal newAmount) {
        if (!opening) {
            throw new IllegalStateException("only the opening entry is priced afterwards");
        }
        if (newAmount == null || newAmount.signum() < 0 || newAmount.scale() > 4) {
            throw new IllegalArgumentException(
                    "an amount is not negative, with at most 4 decimals");
        }
        this.amount = newAmount;
    }

    /** Records that this entry wrote the ledger transaction. It must be priced. */
    public MetalEntry recordedWith(UUID newTransactionId) {
        if (id != null || amount == null) {
            throw new IllegalStateException("a priced entry that is not yet saved");
        }
        this.transactionId = Objects.requireNonNull(newTransactionId, "transactionId");
        return this;
    }

    /** The entry a holding is created with. It carries no price until one is said. */
    public MetalEntry asOpening() {
        if (id != null || kind != MetalEntryKind.BOUGHT || amount != null) {
            throw new IllegalStateException("an unpriced Bought that is not yet saved");
        }
        this.opening = true;
        return this;
    }

    public Optional<BigDecimal> amount() {
        return Optional.ofNullable(amount);
    }

    public Optional<UUID> transactionId() {
        return Optional.ofNullable(transactionId);
    }

    /** Whether this is the entry the holding was created with: "Owned before", not a purchase. */
    public boolean isOpening() {
        return opening;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID assetId() {
        return assetId;
    }

    public MetalEntryKind kind() {
        return kind;
    }

    public LocalDate entryDate() {
        return entryDate;
    }

    public BigDecimal quantity() {
        return quantity;
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** What this entry does to the holding: plus for Bought, minus for Sold. */
    public MetalMovements.Movement movement() {
        return new MetalMovements.Movement(entryDate, kind.signed(quantity));
    }

    /** Ids only: a quantity says what is in the house. */
    @Override
    public String toString() {
        return "MetalEntry[id=" + id + ", assetId=" + assetId + "]";
    }
}
