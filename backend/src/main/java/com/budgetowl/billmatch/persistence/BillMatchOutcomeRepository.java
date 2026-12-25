package com.budgetowl.billmatch.persistence;

import com.budgetowl.billmatch.domain.BillMatchOutcome;
import com.budgetowl.billmatch.domain.BillMatchOutcome.Kind;
import com.budgetowl.period.persistence.PeriodLedgerRepository;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** What was decided about each row (ADR-0083). Every method names a household. */
public interface BillMatchOutcomeRepository extends Repository<BillMatchOutcome, UUID> {

    BillMatchOutcome saveAndFlush(BillMatchOutcome outcome);

    Optional<BillMatchOutcome> findByIdAndHouseholdId(UUID id, UUID householdId);

    boolean existsByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select o from BillMatchOutcome o
            where o.id = :id and o.householdId = :householdId
            """)
    Optional<BillMatchOutcome> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /**
     * Of one kind, the row's date nearest today first (newest), then by id. Rows something else has
     * since attached stay here; the service leaves them out.
     */
    @Query(
            """
            select o from BillMatchOutcome o, Transaction t
            where o.householdId = :householdId
              and t.householdId = :householdId
              and t.id = o.transactionId
              and o.kind = :kind
              and (:unreviewedOnly = false or o.reviewedAt is null)
            order by t.date desc, o.id asc
            """)
    List<BillMatchOutcome> findOfKind(
            @Param("householdId") UUID householdId,
            @Param("kind") Kind kind,
            @Param("unreviewedOnly") boolean unreviewedOnly,
            Pageable page);

    /** Open questions: asked, about a row nothing in the plan owns now. Newest row first. */
    String OPEN_ASKS =
            """
            from BillMatchOutcome o, Transaction t
            where o.householdId = :householdId
              and t.householdId = :householdId
              and t.id = o.transactionId
              and o.kind = com.budgetowl.billmatch.domain.BillMatchOutcome.Kind.ASKED
              and not\s
            """
                    + PeriodLedgerRepository.OWNED;

    @Query("select o " + OPEN_ASKS + " order by t.date desc, o.id asc")
    List<BillMatchOutcome> findOpenAsks(@Param("householdId") UUID householdId, Pageable page);

    @Query("select count(o) " + OPEN_ASKS)
    long countOpenAsks(@Param("householdId") UUID householdId);

    @Query(
            """
            select o from BillMatchOutcome o
            where o.householdId = :householdId and o.id in :ids
            order by o.id asc
            """)
    List<BillMatchOutcome> findAllByIds(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);
}
