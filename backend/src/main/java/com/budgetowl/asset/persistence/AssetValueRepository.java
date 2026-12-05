package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.AssetValue;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The values typed for assets. Every method takes a {@code householdId}. */
public interface AssetValueRepository extends Repository<AssetValue, UUID> {

    AssetValue saveAndFlush(AssetValue value);

    /** The household's own entry for a day: at most one, {@code ux_asset_values_manual_day}. */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
              and v.valueAsOf = :valueAsOf and v.source = com.budgetowl.asset.domain.AssetValueSource.MANUAL
            """)
    Optional<AssetValue> findManualOnDay(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("valueAsOf") LocalDate valueAsOf);

    /** One entry of one asset of one household; any other combination is empty. */
    Optional<AssetValue> findByIdAndHouseholdIdAndAssetId(UUID id, UUID householdId, UUID assetId);

    void delete(AssetValue value);

    long countByHouseholdIdAndAssetId(UUID householdId, UUID assetId);

    /**
     * Each of these assets' latest entries: the asset's current manual value. Entries tied on the
     * date are all returned, the later created last, so the one that wins is the last for an asset.
     */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId
              and v.assetId in :assetIds
              and v.valueAsOf = (select max(w.valueAsOf) from AssetValue w
                                 where w.householdId = :householdId and w.assetId = v.assetId)
            order by v.assetId asc, v.createdAt asc
            """)
    List<AssetValue> findLatest(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);

    /** One asset's history, newest first. */
    @Query(
            value =
                    """
                    select v from AssetValue v
                    where v.householdId = :householdId and v.assetId = :assetId
                    order by v.valueAsOf desc, v.createdAt desc
                    """,
            countQuery =
                    """
                    select count(v) from AssetValue v
                    where v.householdId = :householdId and v.assetId = :assetId
                    """)
    Page<AssetValue> findHistory(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            Pageable pageable);

    /** Every entry of one asset, oldest first, ties by created. */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
            order by v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValue> findAllForAsset(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);

    /** Every entry of the household's assets, oldest first, ties by created. */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId
            order by v.assetId asc, v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValue> findAllForHousehold(@Param("householdId") UUID householdId);

    /**
     * What the trend reads: every value from {@code from} on, plus each asset's latest value before
     * it, oldest first.
     */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId
              and (v.valueAsOf >= :from
                   or v.valueAsOf = (select max(w.valueAsOf) from AssetValue w
                                     where w.householdId = :householdId
                                       and w.assetId = v.assetId
                                       and w.valueAsOf < :from))
            order by v.assetId asc, v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValue> findHistoryFrom(
            @Param("householdId") UUID householdId, @Param("from") LocalDate from);
}
