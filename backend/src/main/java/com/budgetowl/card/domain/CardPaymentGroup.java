package com.budgetowl.card.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One lump sum over two or more cards, paid from one account on one date ({@code
 * card_payment_groups}, V51). It owns nothing: each card's payment is its own transfer, and every
 * leg of those transfers points here, so one bank line can later be matched to the group (#65).
 *
 * <p>{@link #total()} is what the transfers still in it add up to. An undo of one card's payment
 * shrinks it, and the row goes with the last transfer.
 */
@Entity
@Table(name = "card_payment_groups")
public class CardPaymentGroup implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "from_account_id", updatable = false)
    private UUID fromAccountId;

    @Column(name = "date", nullable = false, updatable = false)
    private LocalDate date;

    @Column(name = "total", nullable = false)
    private BigDecimal total;

    @Column(name = "currency", nullable = false, updatable = false)
    private String currency;

    /** The bank line an import matched this lump sum to (V52), or null. Set once, at creation. */
    @Column(name = "external_id", updatable = false)
    private String externalId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardPaymentGroup() {
        // Hibernate.
    }

    /**
     * @param householdId the caller's verified membership's, never the request's
     */
    public static CardPaymentGroup of(
            UUID householdId, UUID fromAccountId, LocalDate date, Money total) {
        Objects.requireNonNull(householdId, "householdId");
        CardPaymentGroup group = new CardPaymentGroup();
        group.householdId = householdId;
        group.fromAccountId = Objects.requireNonNull(fromAccountId, "fromAccountId");
        group.date = Objects.requireNonNull(date, "date");
        group.total = Objects.requireNonNull(total, "total").amount();
        group.currency = total.currency().getCurrencyCode();
        return group;
    }

    public UUID id() {
        return id;
    }

    /** Set by an import, before the group is first saved. */
    public void importedAs(String sourceId) {
        this.externalId = sourceId;
    }

    public java.util.Optional<String> externalId() {
        return java.util.Optional.ofNullable(externalId);
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public BigDecimal total() {
        return total;
    }

    /** Follows what the transfers still in the group add up to. */
    public void totalling(BigDecimal remaining) {
        if (Objects.requireNonNull(remaining, "remaining").signum() <= 0) {
            throw new IllegalArgumentException("a group that pays nothing is deleted, not kept");
        }
        this.total = remaining;
    }

    /** Ids only: the total is somebody's money. */
    @Override
    public String toString() {
        return "CardPaymentGroup[id=" + id + "]";
    }
}
