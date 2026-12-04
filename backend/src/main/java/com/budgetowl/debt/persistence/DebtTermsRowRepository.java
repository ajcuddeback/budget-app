package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.DebtTermsRow;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Debts' terms. Every method takes a {@code householdId}, as everywhere. */
public interface DebtTermsRowRepository extends Repository<DebtTermsRow, UUID> {

    DebtTermsRow save(DebtTermsRow row);

    void delete(DebtTermsRow row);

    /** Every row of the household's debts, in one query, oldest first per debt. */
    @Query(
            """
            select t from DebtTermsRow t
            where t.householdId = :householdId
            order by t.debtId asc, t.effectiveMonth asc nulls first
            """)
    List<DebtTermsRow> findForHousehold(@Param("householdId") UUID householdId);

    /** Every row of these debts, in one query for the whole list. */
    @Query(
            """
            select t from DebtTermsRow t
            where t.householdId = :householdId
              and t.debtId in :debtIds
            order by t.debtId asc, t.effectiveMonth asc nulls first
            """)
    List<DebtTermsRow> findForDebts(
            @Param("householdId") UUID householdId, @Param("debtIds") Collection<UUID> debtIds);

    @Query(
            """
            select t from DebtTermsRow t
            where t.householdId = :householdId
              and t.debtId = :debtId
              and t.id = :id
            """)
    Optional<DebtTermsRow> findOne(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("id") UUID id);

    @Query(
            """
            select count(t) from DebtTermsRow t
            where t.householdId = :householdId
              and t.debtId = :debtId
            """)
    long countForDebt(@Param("householdId") UUID householdId, @Param("debtId") UUID debtId);

    /**
     * The rows a change from {@code from} replaces: every dated row starting on or after it.
     *
     * <p>Not {@code flushAutomatically}: that flushes the whole persistence context, the bill or
     * debt being edited included, and its version would move twice in one request. The delete
     * touches only this table, which nothing pending has written yet.
     */
    @Modifying
    @Query(
            """
            delete from DebtTermsRow t
            where t.householdId = :householdId
              and t.debtId = :debtId
              and t.effectiveMonth >= :from
            """)
    int deleteFrom(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("from") LocalDate from);
}
