package com.budgetowl.billmatch.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What was decided about one row by its statement name, once (ADR-0083). One per row: the row is
 * never decided again, whatever syncs or saves follow.
 */
@Entity
@Table(name = "bill_match_outcomes")
public class BillMatchOutcome implements HouseholdOwned {

    /** Where a row stands. */
    public enum Kind {
        /** Linked as a bill's payment on its own; listed on Home until reviewed. */
        MARKED,
        /** A question in Needs you. */
        ASKED,
        /** Answered with Mark paid. */
        SETTLED,
        /** Not this bill, or an Undo: never marked or asked about again. */
        REFUSED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason")
    private AskReason reason;

    @Column(name = "bill_id")
    private UUID billId;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "paid_before_fill", precision = 19, scale = 4)
    private BigDecimal paidBeforeFill;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factories. Does nothing and cannot throw. */
    protected BillMatchOutcome() {
        // Hibernate.
    }

    /**
     * Marked paid on its own.
     *
     * @param paidBeforeFill the amount the occurrence was paid at when the row filled a "Paid, no
     *     transaction" one; null otherwise
     */
    public static BillMatchOutcome marked(
            UUID householdId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            BigDecimal paidBeforeFill,
            UUID decidedBy) {
        BillMatchOutcome outcome = start(householdId, transactionId, Kind.MARKED, decidedBy);
        outcome.billId = Objects.requireNonNull(billId, "billId");
        outcome.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        outcome.paidBeforeFill = paidBeforeFill;
        return outcome;
    }

    /** A question: {@code billId} the bill it is about (the first of several), or null. */
    public static BillMatchOutcome asked(
            UUID householdId,
            UUID transactionId,
            AskReason reason,
            UUID billId,
            LocalDate dueDate,
            UUID decidedBy) {
        BillMatchOutcome outcome = start(householdId, transactionId, Kind.ASKED, decidedBy);
        outcome.reason = Objects.requireNonNull(reason, "reason");
        outcome.billId = billId;
        outcome.dueDate = dueDate;
        return outcome;
    }

    private static BillMatchOutcome start(
            UUID householdId, UUID transactionId, Kind kind, UUID decidedBy) {
        BillMatchOutcome outcome = new BillMatchOutcome();
        outcome.householdId = Objects.requireNonNull(householdId, "householdId");
        outcome.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        outcome.kind = kind;
        outcome.decidedBy = decidedBy;
        return outcome;
    }

    /** Mark paid, from the question: the person linked it to this bill's date. */
    public void settled(UUID billIdChosen, LocalDate dueDateChosen, UUID by) {
        requireKind(Kind.ASKED);
        Objects.requireNonNull(billIdChosen, "billId");
        Objects.requireNonNull(dueDateChosen, "dueDate");
        this.kind = Kind.SETTLED;
        this.reason = null;
        this.billId = billIdChosen;
        this.dueDate = dueDateChosen;
        this.decidedBy = by;
    }

    /** Not this bill (a question), or Undo (a mark): never again. */
    public void refused(UUID by) {
        if (kind != Kind.ASKED && kind != Kind.MARKED) {
            throw new IllegalStateException("only a mark or a question can be refused");
        }
        this.kind = Kind.REFUSED;
        this.reason = null;
        this.paidBeforeFill = null;
        this.decidedBy = by;
    }

    /** Home's line was dismissed. Only a mark has one; seen twice is seen once. */
    public void reviewed(Instant at) {
        if (kind == Kind.MARKED && reviewedAt == null) {
            this.reviewedAt = Objects.requireNonNull(at, "at");
        }
    }

    private void requireKind(Kind expected) {
        if (kind != expected) {
            throw new IllegalStateException("not " + expected);
        }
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

    public Kind kind() {
        return kind;
    }

    public Optional<AskReason> reason() {
        return Optional.ofNullable(reason);
    }

    public Optional<UUID> billId() {
        return Optional.ofNullable(billId);
    }

    public Optional<LocalDate> dueDate() {
        return Optional.ofNullable(dueDate);
    }

    public Optional<BigDecimal> paidBeforeFill() {
        return Optional.ofNullable(paidBeforeFill);
    }

    public Optional<Instant> reviewedAt() {
        return Optional.ofNullable(reviewedAt);
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    @Override
    public String toString() {
        return "BillMatchOutcome[id=" + id + ", kind=" + kind + "]";
    }
}
