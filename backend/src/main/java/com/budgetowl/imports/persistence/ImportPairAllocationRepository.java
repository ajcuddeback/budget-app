package com.budgetowl.imports.persistence;

import com.budgetowl.imports.domain.ImportPairAllocation;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** What each pair's import allocated, for its undo. Every method names the household (ADR-0017). */
public interface ImportPairAllocationRepository extends Repository<ImportPairAllocation, UUID> {

    ImportPairAllocation save(ImportPairAllocation allocation);

    List<ImportPairAllocation> findAllByHouseholdIdAndPairId(UUID householdId, UUID pairId);
}
