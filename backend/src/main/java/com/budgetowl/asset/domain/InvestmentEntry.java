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
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * A dated Bought or Sold entry of an investment position (V74). Shares, not money: an entry records
 * no price and moves no account (#99). Never edited; a wrong one is deleted and entered again, so
 * the never-below-zero rule is checked in one place.
 */
@Entity
@Table(name = "investment_entries")
public class InvestmentEntry implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Column(name = "position_id", nullable = false, updatable = false)
    private UUID positionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private MetalEntryKind kind;

    @Column(name = "entry_date", nullable = false, updatable = false)
    private LocalDate entryDate;

    @Column(name = "quantity", nullable = false, updatable = false)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, updatable = false)
    private InvestmentSource source;

    @Column(name = "opening", nullable = false, updatable = false)
    private boolean opening;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected InvestmentEntry() {
        // Hibernate, and of().
    }

    /**
     * @param quantity above zero, at most eight decimals, below the maximum
     * @throws IllegalArgumentException for anything else
     */
    public static InvestmentEntry of(
            InvestmentPosition position,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            InvestmentSource source) {
        Objects.requireNonNull(position, "position");
        if (quantity == null
                || quantity.signum() <= 0
                || quantity.compareTo(InvestmentPosition.MAXIMUM_QUANTITY) >= 0
                || quantity.stripTrailingZeros().scale() > InvestmentPosition.QUANTITY_SCALE) {
            throw new IllegalArgumentException("a quantity is above zero, with at most 8 decimals");
        }
        InvestmentEntry entry = new InvestmentEntry();
        entry.householdId = position.householdId();
        entry.assetId = position.assetId();
        entry.positionId = Objects.requireNonNull(position.id(), "a saved position");
        entry.kind = Objects.requireNonNull(kind, "kind");
        entry.entryDate = Objects.requireNonNull(date, "date");
        entry.quantity =
                quantity.setScale(InvestmentPosition.QUANTITY_SCALE, RoundingMode.UNNECESSARY);
        entry.source = Objects.requireNonNull(source, "source");
        return entry;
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

    public UUID positionId() {
        return positionId;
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

    public InvestmentSource source() {
        return source;
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** The entry a position is created with (#90): a Bought, shown as "Owned before {date}". */
    public InvestmentEntry asOpening() {
        if (id != null || kind != MetalEntryKind.BOUGHT) {
            throw new IllegalStateException("a Bought that is not yet saved");
        }
        this.opening = true;
        return this;
    }

    /** Whether this is the entry the position was created with. */
    public boolean isOpening() {
        return opening;
    }

    /** The entry as it moves the position: plus for Bought, minus for Sold. */
    public MetalMovements.Movement movement() {
        return new MetalMovements.Movement(entryDate, kind.signed(quantity));
    }

    @Override
    public String toString() {
        return "InvestmentEntry[id=" + id + ", positionId=" + positionId + "]";
    }
}
