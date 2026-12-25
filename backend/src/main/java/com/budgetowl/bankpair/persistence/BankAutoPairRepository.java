package com.budgetowl.bankpair.persistence;

import com.budgetowl.bankpair.domain.BankAutoPair;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The pairs the matcher made. Every method names the household (ADR-0017). */
public interface BankAutoPairRepository extends Repository<BankAutoPair, UUID> {

    BankAutoPair saveAndFlush(BankAutoPair pair);

    Optional<BankAutoPair> findByIdAndHouseholdId(UUID id, UUID householdId);

    /** The same, held until the transaction ends, so an undo and a dismiss of one pair queue. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from BankAutoPair p where p.id = :id and p.householdId = :householdId")
    Optional<BankAutoPair> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /** Automatic pairs since {@code since} whose notice still shows, newest first. */
    @Query(
            """
            select p from BankAutoPair p
            where p.householdId = :householdId
              and p.chosen = false
              and p.dismissedAt is null
              and p.undoneAt is null
              and p.createdAt >= :since
            order by p.createdAt desc, p.id asc
            """)
    List<BankAutoPair> notices(
            @Param("householdId") UUID householdId, @Param("since") Instant since);

    /** Every pair, of any state, that names one of these rows: the refusal memory. */
    @Query(
            """
            select p from BankAutoPair p
            where p.householdId = :householdId
              and (p.outTransactionId in :ids or p.inTransactionId in :ids)
            """)
    List<BankAutoPair> naming(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);
}
