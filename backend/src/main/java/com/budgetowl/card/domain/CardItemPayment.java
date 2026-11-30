package com.budgetowl.card.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * How much of one card item one payment into the card paid ({@code card_item_payments}, V25).
 *
 * <p>Written once by <b>Pay from</b> and never edited: undoing the payment deletes its transfer,
 * and the database deletes these rows with it. Whether an item is paid is derived from the sum of
 * these against the item, never stored.
 */
@Entity
@Table(name = "card_item_payments")
public class CardItemPayment implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "item_id", nullable = false, updatable = false)
    private UUID itemId;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    /** Positive, in the card's currency. ADR-0006. */
    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardItemPayment() {
        // Hibernate.
    }

    /**
     * @param householdId the household both rows belong to, already resolved from the caller's
     *     membership — the composite foreign keys refuse any other
     * @param amount positive
     */
    public static CardItemPayment of(
            UUID householdId, UUID itemId, UUID paymentId, BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("a card item payment pays a positive amount");
        }
        CardItemPayment payment = new CardItemPayment();
        payment.householdId = Objects.requireNonNull(householdId, "householdId");
        payment.itemId = Objects.requireNonNull(itemId, "itemId");
        payment.paymentId = Objects.requireNonNull(paymentId, "paymentId");
        payment.amount = amount;
        return payment;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID itemId() {
        return itemId;
    }

    public UUID paymentId() {
        return paymentId;
    }

    public BigDecimal amount() {
        return amount;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || (other instanceof CardItemPayment that && id != null && id.equals(that.id));
    }

    @Override
    public int hashCode() {
        return CardItemPayment.class.hashCode();
    }

    /** No amount: it is somebody's money. */
    @Override
    public String toString() {
        return "CardItemPayment[id=" + id + ", itemId=" + itemId + ", paymentId=" + paymentId + "]";
    }
}
