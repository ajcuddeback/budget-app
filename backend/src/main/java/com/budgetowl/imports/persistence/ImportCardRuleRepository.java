package com.budgetowl.imports.persistence;

import com.budgetowl.imports.domain.ImportCardRule;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * Card payment rules. Every method names the household (ADR-0017); there is no {@code findById}.
 */
public interface ImportCardRuleRepository extends Repository<ImportCardRule, UUID> {

    ImportCardRule saveAndFlush(ImportCardRule rule);

    void delete(ImportCardRule rule);

    List<ImportCardRule> findAllByHouseholdId(UUID householdId);

    List<ImportCardRule> findAllByHouseholdIdAndCardAccountIdOrderByPatternAscIdAsc(
            UUID householdId, UUID cardAccountId);

    Optional<ImportCardRule> findByIdAndHouseholdId(UUID id, UUID householdId);

    Optional<ImportCardRule> findByHouseholdIdAndPattern(UUID householdId, String pattern);

    long countByHouseholdId(UUID householdId);
}
