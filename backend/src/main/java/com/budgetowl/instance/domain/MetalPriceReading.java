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
import java.util.Objects;

/**
 * One accepted spot price per troy ounce, kept in full detail (V53, #80). {@link MetalPrice} stays
 * the day's last price that the rest of the app reads; this is every price that led to it, for the
 * metal value history. Readings older than a year are compressed into the day's {@link MetalPrice}
 * row and deleted.
 *
 * <p>Instance data, not household data: public market information, so there is no household.
 */
@Entity
@Table(name = "metal_price_readings")
public class MetalPriceReading {

    @EmbeddedId private Key key;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Column(name = "currency", nullable = false)
    private String currency;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    protected MetalPriceReading() {
        // for JPA
    }

    public static MetalPriceReading of(
            Metal metal, Instant takenAt, BigDecimal price, Instant fetchedAt) {
        MetalPriceReading row = new MetalPriceReading();
        row.key = new Key(metal, takenAt);
        row.price = Objects.requireNonNull(price, "price").setScale(4, RoundingMode.HALF_EVEN);
        row.currency = MetalPrice.CURRENCY;
        row.fetchedAt = Objects.requireNonNull(fetchedAt, "fetchedAt");
        return row;
    }

    public Metal metal() {
        return key.metal;
    }

    public Instant takenAt() {
        return key.takenAt;
    }

    public BigDecimal price() {
        return price;
    }

    public Instant fetchedAt() {
        return fetchedAt;
    }

    @Override
    public String toString() {
        return "MetalPriceReading[metal=" + key.metal + ", takenAt=" + key.takenAt + "]";
    }

    /** The primary key: one reading per metal per moment. */
    @Embeddable
    public static final class Key implements Serializable {

        private static final long serialVersionUID = 1L;

        @Enumerated(EnumType.STRING)
        @Column(name = "metal", nullable = false)
        private Metal metal;

        @Column(name = "taken_at", nullable = false)
        private Instant takenAt;

        Key() {
            // for JPA
        }

        public Key(Metal metal, Instant takenAt) {
            this.metal = Objects.requireNonNull(metal, "metal");
            this.takenAt = Objects.requireNonNull(takenAt, "takenAt");
        }

        public Metal metal() {
            return metal;
        }

        public Instant takenAt() {
            return takenAt;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key that && metal == that.metal && takenAt.equals(that.takenAt);
        }

        @Override
        public int hashCode() {
            return Objects.hash(metal, takenAt);
        }
    }
}
