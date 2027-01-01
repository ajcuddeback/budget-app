package com.budgetowl.bill.persistence;

import com.budgetowl.bill.domain.Bill;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Bills.
 *
 * <p>Every method takes a {@code householdId} or the entity itself — see {@code AccountRepository}
 * for the reasoning and {@code ArchitectureTest} for what fails the build if one does not. Sorting
 * is fixed in the queries, never taken from a parameter.
 *
 * <p><b>Not paged.</b> A household has a handful of bills, the Bills &amp; Income page shows all of
 * them, and the page's headline figure is a sum over every one — a paged list would make that sum
 * either wrong or a second query. {@code BillService.MAXIMUM_PER_HOUSEHOLD} is the bound.
 */
public interface BillRepository extends Repository<Bill, UUID> {

    Bill save(Bill bill);

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    Bill saveAndFlush(Bill bill);

    /** Deletes the bill and, by {@code fk_bill_occurrences_bill}, everything recorded about it. */
    void delete(Bill bill);

    Optional<Bill> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * Locked {@code FOR UPDATE} until the transaction ends: what serialises a hand-marked
     * occurrence and a card payment's automatic match of the same bill.
     */
    @org.springframework.data.jpa.repository.Lock(
            jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bill b where b.id = :id and b.householdId = :householdId")
    Optional<Bill> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /**
     * One household's bills, retired ones included or not.
     *
     * <p>A retired bill is still listed when asked for: it holds the record of the periods it was
     * paid in, and hiding it would make last March unexplainable.
     */
    @Query(
            """
            select b from Bill b
            where b.householdId = :householdId
              and (:includeInactive = true or b.active = true)
            order by lower(b.name) asc, b.id asc
            """)
    List<Bill> findAllForHousehold(
            @Param("householdId") UUID householdId,
            @Param("includeInactive") boolean includeInactive);

    long countByHouseholdId(UUID householdId);

    /**
     * Whether the bill is saving up (ADR-0093): it has a fund that is open, or switched off but
     * still counting this month (L6). Reads the flag, never the fund, so a debt link can refuse it
     * (D4); allow-listed in {@code BillFundBoundaryArchitectureTest}.
     */
    @Query(
            """
            select count(g) > 0 from Goal g
            where g.householdId = :householdId
              and g.billId = :billId
              and (g.savingUntil is null or g.savingUntil > :periodStart)
            """)
    boolean isSavingUp(
            @Param("billId") UUID billId,
            @Param("householdId") UUID householdId,
            @Param("periodStart") java.time.LocalDate periodStart);
}
