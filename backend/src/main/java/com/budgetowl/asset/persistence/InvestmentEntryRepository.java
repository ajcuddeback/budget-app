package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.InvestmentEntry;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The Bought and Sold entries of investment positions (#99). Every method takes a household. */
public interface InvestmentEntryRepository extends Repository<InvestmentEntry, UUID> {

    InvestmentEntry saveAndFlush(InvestmentEntry entry);

    void delete(InvestmentEntry entry);

    Optional<InvestmentEntry> findByIdAndHouseholdIdAndPositionId(
            UUID id, UUID householdId, UUID positionId);

    @Query(
            """
            select count(e) from InvestmentEntry e
            where e.householdId = :householdId and e.positionId = :positionId
              and e.source = com.budgetowl.asset.domain.InvestmentSource.MANUAL
            """)
    long countManual(@Param("householdId") UUID householdId, @Param("positionId") UUID positionId);

    /** One position's entries, oldest first: the order its quantity is summed in. */
    @Query(
            """
            select e from InvestmentEntry e
            where e.householdId = :householdId and e.positionId = :positionId
            order by e.entryDate asc, e.createdAt asc, e.id asc
            """)
    List<InvestmentEntry> findAllForPosition(
            @Param("householdId") UUID householdId, @Param("positionId") UUID positionId);

    /** One position's entries, newest first, a page at a time. */
    @Query(
            value =
                    """
                    select e from InvestmentEntry e
                    where e.householdId = :householdId and e.positionId = :positionId
                    order by e.entryDate desc, e.createdAt desc, e.id desc
                    """,
            countQuery =
                    """
                    select count(e) from InvestmentEntry e
                    where e.householdId = :householdId and e.positionId = :positionId
                    """)
    Page<InvestmentEntry> findPageForPosition(
            @Param("householdId") UUID householdId,
            @Param("positionId") UUID positionId,
            Pageable pageable);

    /** Every entry of these investments, for their value by the day. */
    @Query(
            """
            select e from InvestmentEntry e
            where e.householdId = :householdId and e.assetId in :assetIds
            order by e.positionId asc, e.entryDate asc, e.createdAt asc, e.id asc
            """)
    List<InvestmentEntry> findAllForAssets(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);
}
