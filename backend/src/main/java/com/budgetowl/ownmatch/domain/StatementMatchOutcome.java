package com.budgetowl.ownmatch.domain;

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
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What was decided about one row by a paycheck's or a loan's statement name, once (#176, AG1 and
 * AG3). One per row: the row is never decided again, whatever syncs or saves follow.
 */
@Entity
@Table(name = "statement_match_outcomes")
public class StatementMatchOutcome implements HouseholdOwned {

    /** Whose question the row is. */
    public enum Subject {
        /** Money in: a paycheck's deposit. */
        PAYCHECK,
        /** Money out: a loan's payment. */
        DEBT
    }

    /** Where a row stands. */
    public enum Kind {
        /** Linked on its own; listed in Needs you with its Undo until reviewed. */
        MARKED,
        /** A question in Needs you. */
        ASKED,
        /** Answered Yes. */
        SETTLED,
        /** No, or an Undo: never linked or asked about again. */
        REFUSED
    }

    /** Why it was asked rather than linked. */
    public enum Reason {
        /** The amount is not the paycheck's (or the loan's regular payment). */
        OUT_OF_RANGE,
        /** Two paychecks of the source fall within the days either side. */
        TWO_DATES,
        /** The name fits more than one source or debt. */
        SEVERAL,
        /** A payment is already logged on the loan that month. */
        ALREADY_PAID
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
    @Column(name = "subject", nullable = false, updatable = false)
    private Subject subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason")
    private Reason reason;

    @Column(name = "income_source_id")
    private UUID incomeSourceId;

    @Column(name = "pay_date")
    private LocalDate payDate;

    @Column(name = "filled", nullable = false)
    private boolean filled;

    @Column(name = "debt_id")
    private UUID debtId;

    @Column(name = "debt_payment_id")
    private UUID debtPaymentId;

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
    protected StatementMatchOutcome() {
        // Hibernate.
    }

    private static StatementMatchOutcome of(
            UUID householdId, UUID transactionId, Subject subject, Kind kind, UUID decidedBy) {
        StatementMatchOutcome made = new StatementMatchOutcome();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        made.subject = Objects.requireNonNull(subject, "subject");
        made.kind = Objects.requireNonNull(kind, "kind");
        made.decidedBy = decidedBy;
        return made;
    }

    /** The row was linked as this paycheck's deposit on its own. */
    public static StatementMatchOutcome paycheckMarked(
            UUID householdId,
            UUID transactionId,
            UUID sourceId,
            LocalDate payDate,
            boolean filled,
            UUID decidedBy) {
        StatementMatchOutcome made =
                of(householdId, transactionId, Subject.PAYCHECK, Kind.MARKED, decidedBy);
        made.incomeSourceId = Objects.requireNonNull(sourceId, "sourceId");
        made.payDate = Objects.requireNonNull(payDate, "payDate");
        made.filled = filled;
        return made;
    }

    /** The row was recorded as this loan's payment on its own. */
    public static StatementMatchOutcome debtMarked(
            UUID householdId, UUID transactionId, UUID debtId, UUID paymentId, UUID decidedBy) {
        StatementMatchOutcome made =
                of(householdId, transactionId, Subject.DEBT, Kind.MARKED, decidedBy);
        made.debtId = Objects.requireNonNull(debtId, "debtId");
        made.debtPaymentId = Objects.requireNonNull(paymentId, "paymentId");
        return made;
    }

    /** A question in Needs you about a paycheck (the first source of several) or a loan. */
    public static StatementMatchOutcome asked(
            UUID householdId,
            UUID transactionId,
            Subject subject,
            Reason reason,
            UUID ownerId,
            LocalDate payDate,
            UUID decidedBy) {
        StatementMatchOutcome made = of(householdId, transactionId, subject, Kind.ASKED, decidedBy);
        made.reason = Objects.requireNonNull(reason, "reason");
        if (subject == Subject.PAYCHECK) {
            made.incomeSourceId = ownerId;
            made.payDate = payDate;
        } else {
            made.debtId = ownerId;
        }
        return made;
    }

    /** Answered Yes: linked as this paycheck's deposit. */
    public void settledAsPaycheck(UUID sourceId, LocalDate date, boolean wasFilled, UUID by) {
        this.kind = Kind.SETTLED;
        this.reason = null;
        this.incomeSourceId = Objects.requireNonNull(sourceId, "sourceId");
        this.payDate = Objects.requireNonNull(date, "payDate");
        this.filled = wasFilled;
        this.decidedBy = by;
    }

    /** Answered Yes: recorded as this loan's payment. */
    public void settledAsDebtPayment(UUID debt, UUID paymentId, UUID by) {
        this.kind = Kind.SETTLED;
        this.reason = null;
        this.debtId = Objects.requireNonNull(debt, "debtId");
        this.debtPaymentId = Objects.requireNonNull(paymentId, "paymentId");
        this.decidedBy = by;
    }

    /** No, or an Undo: what it linked is already taken back; never asked about again. */
    public void refuse(UUID by) {
        this.kind = Kind.REFUSED;
        this.reason = null;
        this.debtPaymentId = null;
        this.filled = false;
        this.decidedBy = by;
    }

    /** Dismissed from Needs you. */
    public void review(Instant at) {
        this.reviewedAt = Objects.requireNonNull(at, "at");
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

    public Subject subject() {
        return subject;
    }

    public Kind kind() {
        return kind;
    }

    public Optional<Reason> reason() {
        return Optional.ofNullable(reason);
    }

    public Optional<UUID> incomeSourceId() {
        return Optional.ofNullable(incomeSourceId);
    }

    public Optional<LocalDate> payDate() {
        return Optional.ofNullable(payDate);
    }

    public boolean filled() {
        return filled;
    }

    public Optional<UUID> debtId() {
        return Optional.ofNullable(debtId);
    }

    public Optional<UUID> debtPaymentId() {
        return Optional.ofNullable(debtPaymentId);
    }

    public Optional<Instant> reviewedAt() {
        return Optional.ofNullable(reviewedAt);
    }

    public Instant createdAt() {
        return createdAt;
    }

    /** Ids only. */
    @Override
    public String toString() {
        return "StatementMatchOutcome[id=" + id + ", kind=" + kind + "]";
    }
}
