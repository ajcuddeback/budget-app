package com.budgetowl.bankpair.persistence;

import com.budgetowl.bankpair.domain.BankAutoPairAllocation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The card item allocations a matched card payment made, for its undo. */
public interface BankAutoPairAllocationRepository extends Repository<BankAutoPairAllocation, UUID> {

    BankAutoPairAllocation save(BankAutoPairAllocation allocation);

    @Query(
            """
            select a.allocationId from BankAutoPairAllocation a
            where a.householdId = :householdId and a.autoPairId = :autoPairId
            """)
    List<UUID> allocationIdsOf(
            @Param("householdId") UUID householdId, @Param("autoPairId") UUID autoPairId);
}
