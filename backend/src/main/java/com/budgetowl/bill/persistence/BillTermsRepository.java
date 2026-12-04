package com.budgetowl.bill.persistence;

import com.budgetowl.bill.domain.BillTerms;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Bills' terms. Every method takes a {@code householdId}, as everywhere. */
public interface BillTermsRepository extends Repository<BillTerms, UUID> {

    BillTerms save(BillTerms terms);

    void delete(BillTerms terms);

    /** Every set of terms of the household's bills, in one query, oldest first per bill. */
    @Query(
            """
            select t from BillTerms t
            where t.householdId = :householdId
            order by t.billId asc, t.effectiveFrom asc nulls first
            """)
    List<BillTerms> findForHousehold(@Param("householdId") UUID householdId);

    /** Every set of terms of these bills, in one query for the whole list. */
    @Query(
            """
            select t from BillTerms t
            where t.householdId = :householdId
              and t.billId in :billIds
            order by t.billId asc, t.effectiveFrom asc nulls first
            """)
    List<BillTerms> findForBills(
            @Param("householdId") UUID householdId, @Param("billIds") Collection<UUID> billIds);

    @Query(
            """
            select t from BillTerms t
            where t.householdId = :householdId
              and t.billId = :billId
              and t.id = :id
            """)
    Optional<BillTerms> findOne(
            @Param("householdId") UUID householdId,
            @Param("billId") UUID billId,
            @Param("id") UUID id);

    @Query(
            """
            select count(t) from BillTerms t
            where t.householdId = :householdId
              and t.billId = :billId
            """)
    long countForBill(@Param("householdId") UUID householdId, @Param("billId") UUID billId);

    /**
     * The terms a change from {@code from} replaces: every dated set starting on or after it.
     *
     * <p>Not {@code flushAutomatically}: that flushes the whole persistence context, the bill or
     * debt being edited included, and its version would move twice in one request. The delete
     * touches only this table, which nothing pending has written yet.
     */
    @Modifying
    @Query(
            """
            delete from BillTerms t
            where t.householdId = :householdId
              and t.billId = :billId
              and t.effectiveFrom >= :from
            """)
    int deleteFrom(
            @Param("householdId") UUID householdId,
            @Param("billId") UUID billId,
            @Param("from") LocalDate from);
}
