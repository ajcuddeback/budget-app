package com.budgetowl.card.persistence;

import com.budgetowl.card.domain.CardSettlementAllocation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** What each pairing allocated on a card. Every method names the household (ADR-0017). */
public interface CardSettlementAllocationRepository
        extends Repository<CardSettlementAllocation, UUID> {

    CardSettlementAllocation save(CardSettlementAllocation allocation);

    /** The allocations this pair's settlement made, as allocation ids. */
    @Query(
            """
            select a.allocationId from CardSettlementAllocation a
            where a.householdId = :householdId and a.transferGroupId = :transferGroupId
            """)
    List<UUID> allocationIdsOf(
            @Param("householdId") UUID householdId, @Param("transferGroupId") UUID transferGroupId);
}
