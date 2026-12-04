package com.budgetowl.imports.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.transaction.domain.TransactionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * A recorded row an import adopted a bank line into ({@code import_adoptions}, V52; docs/features/
 * file-import.md rule 13, ADR-0059): what it was before, and what the import set, so undoing the
 * import restores the row exactly and never overwrites a later edit.
 */
@Entity
@Table(name = "import_adoptions")
public class ImportAdoption implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "previous_date", nullable = false, updatable = false)
    private LocalDate previousDate;

    @Column(name = "previous_payee_id", updatable = false)
    private UUID previousPayeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", nullable = false, updatable = false)
    private TransactionStatus previousStatus;

    @Column(name = "adopted_date", nullable = false, updatable = false)
    private LocalDate adoptedDate;

    @Column(name = "adopted_payee_id", updatable = false)
    private UUID adoptedPayeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "adopted_status", nullable = false, updatable = false)
    private TransactionStatus adoptedStatus;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportAdoption() {
        // Hibernate.
    }

    public static ImportAdoption of(
            UUID householdId,
            UUID batchId,
            UUID transactionId,
            LocalDate previousDate,
            UUID previousPayeeId,
            TransactionStatus previousStatus,
            LocalDate adoptedDate,
            UUID adoptedPayeeId,
            TransactionStatus adoptedStatus) {
        ImportAdoption adoption = new ImportAdoption();
        adoption.householdId = Objects.requireNonNull(householdId, "householdId");
        adoption.batchId = Objects.requireNonNull(batchId, "batchId");
        adoption.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        adoption.previousDate = Objects.requireNonNull(previousDate, "previousDate");
        adoption.previousPayeeId = previousPayeeId;
        adoption.previousStatus = Objects.requireNonNull(previousStatus, "previousStatus");
        adoption.adoptedDate = Objects.requireNonNull(adoptedDate, "adoptedDate");
        adoption.adoptedPayeeId = adoptedPayeeId;
        adoption.adoptedStatus = Objects.requireNonNull(adoptedStatus, "adoptedStatus");
        return adoption;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transactionId() {
        return transactionId;
    }

    public LocalDate previousDate() {
        return previousDate;
    }

    public UUID previousPayeeId() {
        return previousPayeeId;
    }

    public TransactionStatus previousStatus() {
        return previousStatus;
    }

    public LocalDate adoptedDate() {
        return adoptedDate;
    }

    public UUID adoptedPayeeId() {
        return adoptedPayeeId;
    }

    public TransactionStatus adoptedStatus() {
        return adoptedStatus;
    }

    @Override
    public String toString() {
        return "ImportAdoption[id=" + id + "]";
    }
}
