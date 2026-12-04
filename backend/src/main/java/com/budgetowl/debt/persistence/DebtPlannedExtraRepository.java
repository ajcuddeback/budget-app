package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.DebtPlannedExtra;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * The extra payments a household has planned (ADR-0057). Every method takes a {@code householdId},
 * as everywhere (ADR-0017): an id in a path is a lookup key, never the predicate.
 *
 * <p>A household holds at most {@code PlannedExtraService.MAXIMUM_PER_HOUSEHOLD} rows, enforced on
 * every insert, so reading them all in one query is bounded. The projection reads them once per
 * request and looks a month up by index, never by scanning per month.
 */
public interface DebtPlannedExtraRepository extends Repository<DebtPlannedExtra, UUID> {

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    DebtPlannedExtra saveAndFlush(DebtPlannedExtra row);

    void delete(DebtPlannedExtra row);

    @Query(
            """
            select e from DebtPlannedExtra e
            where e.householdId = :householdId
              and e.id = :id
            """)
    Optional<DebtPlannedExtra> findOne(
            @Param("householdId") UUID householdId, @Param("id") UUID id);

    /** Every row of the household, oldest month first and then in the order they were added. */
    @Query(
            """
            select e from DebtPlannedExtra e
            where e.householdId = :householdId
            order by e.month asc, e.createdAt asc, e.id asc
            """)
    List<DebtPlannedExtra> findAllForHousehold(@Param("householdId") UUID householdId);

    long countByHouseholdId(UUID householdId);

    /**
     * The household's row, held for the rest of the transaction, so two creates count and insert
     * one after the other and the cap holds. {@code FOR NO KEY UPDATE}, as the envelope series
     * does: it must not wait on a writer that only takes a key-share lock on the row.
     */
    @Query(
            value = "select h.id from households h where h.id = :householdId for no key update",
            nativeQuery = true)
    UUID lockHousehold(@Param("householdId") UUID householdId);
}
