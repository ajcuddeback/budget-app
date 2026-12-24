package com.budgetowl.card.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Cash back a card earned ({@code card_cash_backs}, V76; docs/features/money-flow.md, "Cash back").
 *
 * <p>It names the ledger row that is the money, a credit on the card or a deposit into another
 * account, and holds no amount or date of its own: they are the row's. What it recorded it owns
 * (ADR-0045): undoing a cash back that wrote its row deletes the row; one that used a row the bank
 * brought in (rule 30 of bank-connections.md) leaves the row and only lets go of it. Written once
 * and never edited.
 */
@Entity
@Table(name = "card_cash_backs")
public class CardCashBack implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "card_account_id", nullable = false, updatable = false)
    private UUID cardAccountId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "recorded_transaction", nullable = false, updatable = false)
    private boolean recordedTransaction;

    @Column(name = "filed_bank_row", nullable = false, updatable = false)
    private boolean filedBankRow;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CardCashBack() {
        // Hibernate.
    }

    /**
     * Cash back that wrote its own row.
     *
     * @param householdId the caller's verified household; the composite foreign keys refuse any
     *     other
     */
    public static CardCashBack recorded(UUID householdId, UUID cardAccountId, UUID transactionId) {
        return of(householdId, cardAccountId, transactionId, true, false);
    }

    /**
     * Cash back that used a row the bank brought in.
     *
     * @param filed whether using it filed the row under Cash back, so undo can clear that again
     */
    public static CardCashBack linked(
            UUID householdId, UUID cardAccountId, UUID transactionId, boolean filed) {
        return of(householdId, cardAccountId, transactionId, false, filed);
    }

    private static CardCashBack of(
            UUID householdId,
            UUID cardAccountId,
            UUID transactionId,
            boolean recorded,
            boolean filed) {
        CardCashBack cashBack = new CardCashBack();
        cashBack.householdId = Objects.requireNonNull(householdId, "householdId");
        cashBack.cardAccountId = Objects.requireNonNull(cardAccountId, "cardAccountId");
        cashBack.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        cashBack.recordedTransaction = recorded;
        cashBack.filedBankRow = filed;
        return cashBack;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID cardAccountId() {
        return cardAccountId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    /** Whether this cash back wrote its row, and so undoing it deletes the row. */
    public boolean recordedTransaction() {
        return recordedTransaction;
    }

    /** Whether using the bank's row filed it under Cash back. */
    public boolean filedBankRow() {
        return filedBankRow;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || (other instanceof CardCashBack that && id != null && id.equals(that.id));
    }

    @Override
    public int hashCode() {
        return CardCashBack.class.hashCode();
    }

    @Override
    public String toString() {
        return "CardCashBack[id=" + id + ", cardAccountId=" + cardAccountId + "]";
    }
}
