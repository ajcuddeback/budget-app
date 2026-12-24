package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.PendingMatch;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Held "Same one?" rows. Every method names the household (ADR-0017). */
public interface PendingMatchRepository extends Repository<PendingMatch, UUID> {

    PendingMatch save(PendingMatch match);

    void delete(PendingMatch match);

    Optional<PendingMatch> findByIdAndHouseholdId(UUID id, UUID householdId);

    List<PendingMatch> findAllByHouseholdIdAndLinkId(UUID householdId, UUID linkId);

    @Query(
            value =
                    """
                    select m from PendingMatch m
                    where m.householdId = :householdId
                    order by m.date asc, m.createdAt asc, m.id asc
                    """,
            countQuery = "select count(m) from PendingMatch m where m.householdId = :householdId")
    Page<PendingMatch> findPage(@Param("householdId") UUID householdId, Pageable pageable);

    List<PendingMatch> findAllByHouseholdId(UUID householdId);

    long countByHouseholdId(UUID householdId);

    long countByHouseholdIdAndLinkId(UUID householdId, UUID linkId);
}
