package com.budgetowl.card.domain;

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
 * One card item allocation a pairing made ({@code card_settlement_allocations}, V90): splitting or
 * undoing that pair takes back these and only these (ADR-0082, money-flow.md "Card items").
 */
@Entity
@Table(name = "card_settlement_allocations")
public class CardSettlementAllocation implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "transfer_group_id", nullable = false, updatable = false)
    private UUID transferGroupId;

    @Column(name = "allocation_id", nullable = false, updatable = false)
    private UUID allocationId;

    protected CardSettlementAllocation() {
        // Hibernate.
    }

    public static CardSettlementAllocation of(
            UUID householdId, UUID transferGroupId, UUID allocationId) {
        CardSettlementAllocation made = new CardSettlementAllocation();
        made.householdId = Objects.requireNonNull(householdId, "householdId");
        made.transferGroupId = Objects.requireNonNull(transferGroupId, "transferGroupId");
        made.allocationId = Objects.requireNonNull(allocationId, "allocationId");
        return made;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID transferGroupId() {
        return transferGroupId;
    }

    public UUID allocationId() {
        return allocationId;
    }

    @Override
    public String toString() {
        return "CardSettlementAllocation[id=" + id + "]";
    }
}
