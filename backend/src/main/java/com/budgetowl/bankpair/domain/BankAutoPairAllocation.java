package com.budgetowl.bankpair.domain;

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
 * One card item allocation a matched card payment made ({@code bank_auto_pair_allocations}, V90).
 * Undo deletes exactly these and refuses when the payment holds any other, as an import's pair does
 * (file-import.md rule 13).
 */
@Entity
@Table(name = "bank_auto_pair_allocations")
public class BankAutoPairAllocation implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "auto_pair_id", nullable = false, updatable = false)
    private UUID autoPairId;

    @Column(name = "allocation_id", nullable = false, updatable = false)
    private UUID allocationId;

    protected BankAutoPairAllocation() {
        // Hibernate.
    }

    public static BankAutoPairAllocation of(UUID householdId, UUID autoPairId, UUID allocationId) {
        BankAutoPairAllocation made = new BankAutoPairAllocation();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.autoPairId = Objects.requireNonNull(autoPairId, "autoPairId");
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
        return "BankAutoPairAllocation[id=" + id + "]";
    }
}
