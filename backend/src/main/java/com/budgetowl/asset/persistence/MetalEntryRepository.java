package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.MetalEntry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The Bought and Sold entries of metal holdings. Every method takes a {@code householdId}. */
public interface MetalEntryRepository extends Repository<MetalEntry, UUID> {

    MetalEntry saveAndFlush(MetalEntry entry);

    void delete(MetalEntry entry);

    Optional<MetalEntry> findByIdAndHouseholdIdAndAssetId(UUID id, UUID householdId, UUID assetId);

    long countByHouseholdIdAndAssetId(UUID householdId, UUID assetId);

    /** One holding's entries, oldest first: the order the quantity is summed in. */
    @Query(
            """
            select e from MetalEntry e
            where e.householdId = :householdId and e.assetId = :assetId
            order by e.entryDate asc, e.createdAt asc, e.id asc
            """)
    List<MetalEntry> findAllForAsset(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);

    /** One holding's entries, newest first, a page at a time. */
    @Query(
            value =
                    """
                    select e from MetalEntry e
                    where e.householdId = :householdId and e.assetId = :assetId
                    order by e.entryDate desc, e.createdAt desc, e.id desc
                    """,
            countQuery =
                    """
                    select count(e) from MetalEntry e
                    where e.householdId = :householdId and e.assetId = :assetId
                    """)
    Page<MetalEntry> findPageForAsset(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            Pageable pageable);

    /**
     * Every entry of every holding in the household, for the value history. Bounded by {@code
     * AssetService.MAXIMUM_PER_HOUSEHOLD} holdings of {@code MetalEntryService.MAXIMUM_PER_ASSET}.
     */
    @Query(
            """
            select e from MetalEntry e
            where e.householdId = :householdId
            order by e.assetId asc, e.entryDate asc, e.createdAt asc, e.id asc
            """)
    List<MetalEntry> findAllForHousehold(@Param("householdId") UUID householdId);

    /**
     * The movements of the household's live-priced holdings alone, as a projection: what net worth
     * needs to value them on a past day. Bounded by {@code AssetService.MAXIMUM_PER_HOUSEHOLD}
     * holdings of {@code MetalEntryService.MAXIMUM_PER_ASSET}, and only four columns of each.
     */
    @Query(
            """
            select new com.budgetowl.asset.persistence.MetalMovementRow(
                       e.assetId, e.entryDate, e.kind, e.quantity)
            from MetalEntry e, Asset a
            where e.householdId = :householdId and a.householdId = :householdId
              and a.id = e.assetId
              and a.valuation = com.budgetowl.asset.domain.AssetValuation.LIVE_PRICE
            """)
    List<MetalMovementRow> findMovementsOfLivePriced(@Param("householdId") UUID householdId);
}
