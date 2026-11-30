package com.budgetowl.instance.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A metal's spot price per troy ounce, as accepted on one day (V42, ADR-0049).
 *
 * <p>Instance data, not household data: a spot price is public market information, so like {@link
 * InstanceSettings} this has no household. One row per metal per day, holding that day's latest
 * accepted price, which is what bounds the table and what the assets trend reads as history.
 */
@Entity
@Table(name = "metal_prices")
public class MetalPrice {

    /** The provider's currency, and the only one the schema accepts. */
    public static final String CURRENCY = "USD";

    @EmbeddedId private Key key;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Column(name = "currency", nullable = false)
    private String currency;

    @Column(name = "taken_at", nullable = false)
    private Instant takenAt;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    protected MetalPrice() {
        // for JPA
    }

    public static MetalPrice of(
            Metal metal, LocalDate day, BigDecimal price, Instant takenAt, Instant fetchedAt) {
        MetalPrice row = new MetalPrice();
        row.key = new Key(metal, day);
        row.currency = CURRENCY;
        row.replaceWith(price, takenAt, fetchedAt);
        return row;
    }

    /** A later price for the same day replaces the earlier one. */
    public void replaceWith(BigDecimal newPrice, Instant newTakenAt, Instant newFetchedAt) {
        this.price = Objects.requireNonNull(newPrice, "price").setScale(4, RoundingMode.HALF_EVEN);
        this.takenAt = Objects.requireNonNull(newTakenAt, "takenAt");
        this.fetchedAt = Objects.requireNonNull(newFetchedAt, "fetchedAt");
    }

    public Metal metal() {
        return key.metal;
    }

    public LocalDate day() {
        return key.day;
    }

    public BigDecimal price() {
        return price;
    }

    public String currency() {
        return currency;
    }

    public Instant takenAt() {
        return takenAt;
    }

    public Instant fetchedAt() {
        return fetchedAt;
    }

    @Override
    public String toString() {
        return "MetalPrice[metal=" + key.metal + ", day=" + key.day + "]";
    }

    /** The primary key: one row per metal per day. */
    @Embeddable
    public static class Key implements Serializable {

        private static final long serialVersionUID = 1L;

        @Enumerated(EnumType.STRING)
        @Column(name = "metal", nullable = false)
        private Metal metal;

        @Column(name = "price_day", nullable = false)
        private LocalDate day;

        protected Key() {
            // for JPA
        }

        public Key(Metal metal, LocalDate day) {
            this.metal = Objects.requireNonNull(metal, "metal");
            this.day = Objects.requireNonNull(day, "day");
        }

        public Metal metal() {
            return metal;
        }

        public LocalDate day() {
            return day;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key that && metal == that.metal && day.equals(that.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(metal, day);
        }
    }
}
