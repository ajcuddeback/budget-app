package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.Asset;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Assets. Every method takes a {@code householdId} or the entity itself — see {@code
 * AccountRepository} for the reasoning and {@code ArchitectureTest} for what fails the build if one
 * does not. The order is fixed in the query, never taken from a parameter.
 */
public interface AssetRepository extends Repository<Asset, UUID> {

    /** {@code @Version} is bumped at flush; see {@code AccountRepository.saveAndFlush}. */
    Asset saveAndFlush(Asset asset);

    /** Deletes the asset and, by {@code ON DELETE CASCADE}, its value history. Not its debt. */
    void delete(Asset asset);

    Optional<Asset> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * The same, taking a row lock for the transaction: two entries added to one holding at once
     * must not both check the rule against a quantity the other is changing.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Asset a where a.id = :id and a.householdId = :householdId")
    Optional<Asset> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    long countByHouseholdId(UUID householdId);

    /** A home that follows the house price index, and its household: what the refresh walks. */
    record IndexFollower(UUID householdId, UUID assetId) {}

    /**
     * Every home that follows the house price index, in every household (ADR-0072). <b>The one
     * query here without a household</b>: the refresh is the server's own job, and it reads ids
     * alone, then takes each home by {@link #findByIdAndHouseholdIdForUpdate} with the household it
     * found here.
     */
    @Query(
            """
            select new com.budgetowl.asset.persistence.AssetRepository$IndexFollower(
                a.householdId, a.id)
            from Asset a
            where a.estimate = com.budgetowl.asset.domain.AssetEstimate.HOUSE_PRICE_INDEX
              and a.soldOn is null
            order by a.householdId asc, a.id asc
            """)
    List<IndexFollower> findIndexFollowers();

    /** The asset that secures a debt, if any: {@code ux_assets_debt_id} allows one. */
    Optional<Asset> findByHouseholdIdAndDebtId(UUID householdId, UUID debtId);

    /** One household's assets in the list's order: kind, then name, then id. */
    @Query(
            value =
                    """
                    select a from Asset a
                    where a.householdId = :householdId
                    order by a.kind asc, lower(a.name) asc, a.id asc
                    """,
            countQuery = "select count(a) from Asset a where a.householdId = :householdId")
    Page<Asset> findForHousehold(@Param("householdId") UUID householdId, Pageable pageable);

    /**
     * One household's assets that are still held: not sold, and not a metal holding with nothing
     * left. The same order as {@link #findForHousehold}.
     */
    @Query(
            value =
                    """
                    select a from Asset a
                    where a.householdId = :householdId and a.soldOn is null
                      and not (a.kind = com.budgetowl.asset.domain.AssetKind.PRECIOUS_METAL
                               and a.quantity = 0)
                    order by a.kind asc, lower(a.name) asc, a.id asc
                    """,
            countQuery =
                    """
                    select count(a) from Asset a
                    where a.householdId = :householdId and a.soldOn is null
                      and not (a.kind = com.budgetowl.asset.domain.AssetKind.PRECIOUS_METAL
                               and a.quantity = 0)
                    """)
    Page<Asset> findActiveForHousehold(@Param("householdId") UUID householdId, Pageable pageable);

    /** The ones that have been sold, newest sale first (a metal at nothing, with no date, last). */
    @Query(
            value =
                    """
                    select a from Asset a
                    where a.householdId = :householdId
                      and (a.soldOn is not null
                           or (a.kind = com.budgetowl.asset.domain.AssetKind.PRECIOUS_METAL
                               and a.quantity = 0))
                    order by a.soldOn desc nulls last, lower(a.name) asc, a.id asc
                    """,
            countQuery =
                    """
                    select count(a) from Asset a
                    where a.householdId = :householdId
                      and (a.soldOn is not null
                           or (a.kind = com.budgetowl.asset.domain.AssetKind.PRECIOUS_METAL
                               and a.quantity = 0))
                    """)
    Page<Asset> findSoldForHousehold(@Param("householdId") UUID householdId, Pageable pageable);

    /** Every asset, for net worth. Bounded by {@code AssetService.MAXIMUM_PER_HOUSEHOLD}. */
    @Query(
            """
            select a from Asset a
            where a.householdId = :householdId
            order by a.kind asc, lower(a.name) asc, a.id asc
            """)
    List<Asset> findAllForHousehold(@Param("householdId") UUID householdId);
}
