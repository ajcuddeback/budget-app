package com.budgetowl.asset.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * One dated entry of an asset's value: the amount, the day it was true and where it came from
 * (#102). The latest by date, then by when it was created, is the asset's value; the rest are its
 * history, which the assets trend and the net worth history read. A household's own entries are one
 * per asset per day.
 */
@Entity
@Table(name = "asset_values")
public class AssetValue implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Column(name = "value", nullable = false)
    private BigDecimal value;

    @Column(name = "value_as_of", nullable = false, updatable = false)
    private LocalDate valueAsOf;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, updatable = false)
    private AssetValueSource source = AssetValueSource.MANUAL;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AssetValue() {
        // Hibernate, and of().
    }

    /**
     * @param value not negative, in the asset's currency
     */
    public static AssetValue of(Asset asset, Money value, LocalDate asOf) {
        Objects.requireNonNull(asset, "asset");
        AssetValue row = new AssetValue();
        row.householdId = asset.householdId();
        row.assetId = Objects.requireNonNull(asset.id(), "a saved asset");
        row.valueAsOf = Objects.requireNonNull(asOf, "asOf");
        row.revalue(asset, value);
        return row;
    }

    /**
     * An investment's market value as a bank sync reported it (#99): a valuation, never a ledger
     * row. One per asset per day; a later sync that day revalues it.
     */
    public static AssetValue fromBank(Asset asset, Money value, LocalDate asOf) {
        AssetValue row = of(asset, value, asOf);
        row.source = AssetValueSource.BANK;
        return row;
    }

    /**
     * A home's estimate from the house price index (#150), dated at the end of the quarter it comes
     * from. One per home per day, by {@code ux_asset_values_index_day}.
     */
    public static AssetValue fromIndex(Asset asset, Money value, LocalDate asOf) {
        AssetValue row = of(asset, value, asOf);
        row.source = AssetValueSource.INDEX;
        return row;
    }

    /**
     * A point of a vehicle's depreciation curve (#151): a valuation the server works out, never a
     * ledger row. One per asset per day ({@code ux_asset_values_estimate_day}).
     */
    public static AssetValue estimated(Asset asset, Money value, LocalDate asOf) {
        AssetValue row = of(asset, value, asOf);
        row.source = AssetValueSource.ESTIMATE;
        return row;
    }

    /**
     * The value entry money moved adds to an investment typed by hand (#161, ADR-0079). Its value
     * is the entry before it plus or minus the money, worked out by its move, never typed.
     *
     * @param source {@link AssetValueSource#CONTRIBUTION} or {@link AssetValueSource#WITHDRAWAL}
     */
    public static AssetValue fromMove(
            Asset asset, Money value, LocalDate asOf, AssetValueSource source) {
        if (!source.fromMoneyMoved()) {
            throw new IllegalArgumentException("a move writes a contribution or a withdrawal");
        }
        AssetValue row = of(asset, value, asOf);
        row.source = source;
        return row;
    }

    /** A second value for the same day replaces the first. */
    public void revalue(Asset asset, Money newValue) {
        Objects.requireNonNull(newValue, "value");
        if (!newValue.currency().equals(asset.currency())) {
            throw new IllegalArgumentException("a value is in its asset's currency");
        }
        if (newValue.isNegative()) {
            throw new IllegalArgumentException("a value cannot be negative");
        }
        this.value = newValue.amount();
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

    public BigDecimal value() {
        return value;
    }

    public LocalDate valueAsOf() {
        return valueAsOf;
    }

    public AssetValueSource source() {
        return source;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "AssetValue[id=" + id + ", assetId=" + assetId + "]";
    }
}
