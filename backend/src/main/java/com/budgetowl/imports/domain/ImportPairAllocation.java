package com.budgetowl.imports.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * A card item allocation an import made when it paired a line with a card's own row ({@code
 * import_pair_allocations}, V52). Undo deletes exactly these and refuses when the payment holds any
 * other (file-import.md rule 13).
 */
@Entity
@Table(name = "import_pair_allocations")
public class ImportPairAllocation implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "pair_id", nullable = false, updatable = false)
    private UUID pairId;

    @Column(name = "allocation_id", nullable = false, updatable = false)
    private UUID allocationId;

    protected ImportPairAllocation() {
        // Hibernate.
    }

    public static ImportPairAllocation of(UUID householdId, UUID pairId, UUID allocationId) {
        ImportPairAllocation made = new ImportPairAllocation();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.pairId = Objects.requireNonNull(pairId, "pairId");
        made.allocationId = Objects.requireNonNull(allocationId, "allocationId");
        return made;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID allocationId() {
        return allocationId;
    }

    @Override
    public String toString() {
        return "ImportPairAllocation[id=" + id + "]";
    }
}
