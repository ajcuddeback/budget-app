package com.budgetowl.imports.domain;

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

/**
 * Two rows an import turned into one transfer ({@code import_pairs}, V52; docs/features/
 * file-import.md rules 12 and 13): undoing the import splits the pair back into rows.
 */
@Entity
@Table(name = "import_pairs")
public class ImportPair implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "transfer_group_id", nullable = false, updatable = false)
    private UUID transferGroupId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportPair() {
        // Hibernate.
    }

    public static ImportPair of(UUID householdId, UUID batchId, UUID transferGroupId) {
        ImportPair pair = new ImportPair();
        pair.householdId = Objects.requireNonNull(householdId, "householdId");
        pair.batchId = Objects.requireNonNull(batchId, "batchId");
        pair.transferGroupId = Objects.requireNonNull(transferGroupId, "transferGroupId");
        return pair;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transferGroupId() {
        return transferGroupId;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public String toString() {
        return "ImportPair[id=" + id + "]";
    }
}
