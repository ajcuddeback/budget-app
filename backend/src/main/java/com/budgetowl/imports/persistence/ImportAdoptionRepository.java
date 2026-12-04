package com.budgetowl.imports.persistence;

import com.budgetowl.imports.domain.ImportAdoption;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** What each import adopted, for its undo. Every method names the household (ADR-0017). */
public interface ImportAdoptionRepository extends Repository<ImportAdoption, UUID> {

    ImportAdoption save(ImportAdoption adoption);

    List<ImportAdoption> findAllByHouseholdIdAndBatchIdOrderByTransactionIdAsc(
            UUID householdId, UUID batchId);

    long countByHouseholdIdAndBatchId(UUID householdId, UUID batchId);
}
