package com.budgetowl.imports.persistence;

import com.budgetowl.imports.domain.ImportPair;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** The pairs each import made, for its undo. Every method names the household (ADR-0017). */
public interface ImportPairRepository extends Repository<ImportPair, UUID> {

    ImportPair save(ImportPair pair);

    List<ImportPair> findAllByHouseholdIdAndBatchIdOrderByTransferGroupIdAsc(
            UUID householdId, UUID batchId);

    long countByHouseholdIdAndBatchId(UUID householdId, UUID batchId);
}
