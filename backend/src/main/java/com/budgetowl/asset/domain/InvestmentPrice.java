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
 * A price per share of one position on one day, typed by a member or reported by the bank (V74,
 * #99). One per position per day per source: a second one that day replaces the first.
 */
@Entity
@Table(name = "investment_prices")
public class InvestmentPrice implements HouseholdOwned {

    /** Below the {@code price < 1000000} CHECK. */
    public static final BigDecimal MAXIMUM_PRICE = new BigDecimal("1000000");

    public static final int SCALE = 4;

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

    @Column(name = "price_date", nullable = false, updatable = false)
    private LocalDate priceDate;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, updatable = false)
    private InvestmentSource source;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected InvestmentPrice() {
        // Hibernate, and of().
    }

    /**
     * @throws IllegalArgumentException for the cash line, or a price that is not above zero and
     *     below the maximum at four decimals
     */
    public static InvestmentPrice of(
            InvestmentPosition position,
            LocalDate date,
            BigDecimal price,
            InvestmentSource source) {
        Objects.requireNonNull(position, "position");
        if (position.isCash()) {
            throw new IllegalArgumentException("cash has no price");
        }
        InvestmentPrice row = new InvestmentPrice();
        row.householdId = position.householdId();
        row.assetId = position.assetId();
        row.positionId = Objects.requireNonNull(position.id(), "a saved position");
        row.priceDate = Objects.requireNonNull(date, "date");
        row.source = Objects.requireNonNull(source, "source");
        row.reprice(price);
        return row;
    }

    /** A second price for the same day and source replaces the first. */
    public void reprice(BigDecimal newPrice) {
        if (newPrice == null
                || newPrice.signum() <= 0
                || newPrice.compareTo(MAXIMUM_PRICE) >= 0
                || newPrice.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException(
                    "a price is above zero and below 1,000,000, with at most 4 decimals");
        }
        this.price = newPrice.setScale(SCALE, RoundingMode.UNNECESSARY);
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

    public LocalDate priceDate() {
        return priceDate;
    }

    public BigDecimal price() {
        return price;
    }

    public InvestmentSource source() {
        return source;
    }

    @Override
    public String toString() {
        return "InvestmentPrice[id=" + id + ", positionId=" + positionId + "]";
    }
}
