package com.budgetowl.debt.domain;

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
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What the household said about one card payment and the month's planned extra ({@code
 * card_payment_extras}, V92, #172): it counts toward one, with a part, or it does not ("No", never
 * asked again).
 *
 * <p>A card the plan reads from its account has no debt payment to carry the link (ADR-0058), so
 * this row carries it. For a manually tracked debt linked to a card, the count is on the debt
 * payment the card payment logged and a row here is only ever a "No". Whether a link is allowed is
 * the service's decision, taken under the planned extra's lock; the table's checks are the
 * backstop.
 */
@Entity
@Table(name = "card_payment_extras")
public class CardPaymentExtra implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    /** The card's leg: the money arriving on the card. */
    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "debt_id", nullable = false)
    private UUID debtId;

    @Column(name = "planned_extra_id")
    private UUID plannedExtraId;

    @Column(name = "part")
    private BigDecimal part;

    @Column(name = "answered_by")
    private UUID answeredBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardPaymentExtra() {
        // Hibernate.
    }

    /** A card payment nothing was said about yet. */
    public static CardPaymentExtra of(UUID householdId, UUID transactionId, UUID debtId) {
        CardPaymentExtra made = new CardPaymentExtra();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        made.debtId = Objects.requireNonNull(debtId, "debtId");
        return made;
    }

    /** It counts {@code counted} toward the planned extra, for {@code debt}. */
    public void counts(UUID newDebtId, UUID newPlannedExtraId, Money counted, UUID byUserId) {
        this.debtId = Objects.requireNonNull(newDebtId, "debtId");
        this.plannedExtraId = Objects.requireNonNull(newPlannedExtraId, "plannedExtraId");
        this.part = Objects.requireNonNull(counted, "part").amount();
        this.answeredBy = byUserId;
    }

    /** "No": it counts toward nothing, and is never asked about again. */
    public void declined(UUID byUserId) {
        this.plannedExtraId = null;
        this.part = null;
        this.answeredBy = byUserId;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public UUID debtId() {
        return debtId;
    }

    public Optional<UUID> plannedExtraId() {
        return Optional.ofNullable(plannedExtraId);
    }

    public Optional<BigDecimal> part() {
        return Optional.ofNullable(part);
    }

    /** Carries an amount; never printed. */
    @Override
    public String toString() {
        return "CardPaymentExtra[id=" + id + "]";
    }
}
