package com.budgetowl.income.persistence;

import com.budgetowl.income.domain.IncomeTerms;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Income sources' pay terms. Every method takes a {@code householdId}, as everywhere. */
public interface IncomeTermsRepository extends Repository<IncomeTerms, UUID> {

    IncomeTerms save(IncomeTerms terms);

    /** Every set of terms of these sources, in one query for the whole list. */
    @Query(
            """
            select t from IncomeTerms t
            where t.householdId = :householdId
              and t.incomeSourceId in :sourceIds
            """)
    List<IncomeTerms> findForSources(
            @Param("householdId") UUID householdId, @Param("sourceIds") Collection<UUID> sourceIds);

    @Query(
            """
            select count(t) from IncomeTerms t
            where t.householdId = :householdId
              and t.incomeSourceId = :sourceId
            """)
    long countForSource(@Param("householdId") UUID householdId, @Param("sourceId") UUID sourceId);

    /** The terms a change from {@code from} replaces: every dated set starting on or after it. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from IncomeTerms t
            where t.householdId = :householdId
              and t.incomeSourceId = :sourceId
              and t.effectiveFrom >= :from
            """)
    int deleteFrom(
            @Param("householdId") UUID householdId,
            @Param("sourceId") UUID sourceId,
            @Param("from") LocalDate from);
}
