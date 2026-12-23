package com.budgetowl.bank.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/** A bank row held until somebody answers "Same one?" (rule 22). It has moved no balance. */
@Entity
@Table(name = "bank_pending_matches")
public class PendingMatch implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "link_id", nullable = false, updatable = false)
    private UUID linkId;

    @Column(name = "provider_txn_hash", nullable = false, updatable = false)
    private String providerTxnHash;

    @Column(name = "external_id", nullable = false, updatable = false)
    private String externalId;

    @Column(name = "date", nullable = false, updatable = false)
    private LocalDate date;

    @Column(name = "amount", nullable = false, updatable = false)
    private BigDecimal amount;

    @Column(name = "payee", updatable = false)
    private String payee;

    @Column(name = "note", updatable = false)
    private String note;

    @Column(name = "resembles_transaction_id", nullable = false, updatable = false)
    private UUID resemblesTransactionId;

    @Column(name = "written_transaction_id", updatable = false)
    private UUID writtenTransactionId;

    @Column(name = "recorded_transaction_id", updatable = false)
    private UUID recordedTransactionId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PendingMatch() {
        // Hibernate.
    }

    public static PendingMatch hold(
            UUID householdId,
            UUID linkId,
            String providerTxnHash,
            String externalId,
            LocalDate date,
            BigDecimal amount,
            String payee,
            String note,
            UUID resemblesTransactionId) {
        PendingMatch match = new PendingMatch();
        match.householdId = householdId;
        match.linkId = linkId;
        match.providerTxnHash = providerTxnHash;
        match.externalId = externalId;
        match.date = date;
        match.amount = amount;
        match.payee = payee;
        match.note = note;
        match.resemblesTransactionId = resemblesTransactionId;
        return match;
    }

    /**
     * The reverse question: {@code writtenRow} is the bank's row, already in the ledger, and {@code
     * resemblesTransactionId} one recorded after it.
     */
    public PendingMatch aboutWrittenRow(UUID writtenRow) {
        this.writtenTransactionId = writtenRow;
        this.recordedTransactionId = resemblesTransactionId;
        return this;
    }

    /** The bank row already in the ledger, for a reverse question. */
    public Optional<UUID> writtenTransactionId() {
        return Optional.ofNullable(writtenTransactionId);
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID linkId() {
        return linkId;
    }

    public String providerTxnHash() {
        return providerTxnHash;
    }

    public String externalId() {
        return externalId;
    }

    public LocalDate date() {
        return date;
    }

    public BigDecimal amount() {
        return amount;
    }

    public String payee() {
        return payee;
    }

    public String note() {
        return note;
    }

    public UUID resemblesTransactionId() {
        return resemblesTransactionId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** Amounts and bank text are never logged. */
    @Override
    public String toString() {
        return "PendingMatch[id=" + id + "]";
    }
}
