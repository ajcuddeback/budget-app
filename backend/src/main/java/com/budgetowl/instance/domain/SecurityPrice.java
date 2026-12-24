package com.budgetowl.instance.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A ticker's closing price per share, as the opt-in feed gave it for one day (V74, ADR-0071).
 *
 * <p>Instance data, not household data: a closing price is public market information, so like
 * {@link MetalPrice} this has no household. One row per ticker per day.
 */
@Entity
@Table(name = "security_prices")
public class SecurityPrice {

    /** The feed's currency, and the only one the schema accepts. */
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

    protected SecurityPrice() {
        // for JPA
    }

    public static SecurityPrice of(
            String symbol, LocalDate day, BigDecimal price, Instant takenAt, Instant fetchedAt) {
        SecurityPrice row = new SecurityPrice();
        row.key = new Key(symbol, day);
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

    public String symbol() {
        return key.symbol;
    }

    public LocalDate day() {
        return key.day;
    }

    public BigDecimal price() {
        return price;
    }

    public Instant takenAt() {
        return takenAt;
    }

    public Instant fetchedAt() {
        return fetchedAt;
    }

    @Override
    public String toString() {
        return "SecurityPrice[day=" + key.day + "]";
    }

    /** The primary key: one row per ticker per day. */
    @Embeddable
    public static final class Key implements Serializable {

        private static final long serialVersionUID = 1L;

        @Column(name = "symbol", nullable = false)
        private String symbol;

        @Column(name = "price_day", nullable = false)
        private LocalDate day;

        Key() {
            // for JPA
        }

        public Key(String symbol, LocalDate day) {
            this.symbol = Objects.requireNonNull(symbol, "symbol");
            this.day = Objects.requireNonNull(day, "day");
        }

        public String symbol() {
            return symbol;
        }

        public LocalDate day() {
            return day;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key that && symbol.equals(that.symbol) && day.equals(that.day);
        }

        @Override
        public int hashCode() {
            return Objects.hash(symbol, day);
        }
    }
}
