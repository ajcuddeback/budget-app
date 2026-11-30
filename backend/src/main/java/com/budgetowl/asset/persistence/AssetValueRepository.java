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

    Optional<AssetValue> findByHouseholdIdAndAssetIdAndValueAsOf(
            UUID householdId, UUID assetId, LocalDate valueAsOf);

    long countByHouseholdIdAndAssetId(UUID householdId, UUID assetId);

    /** Each of these assets' latest value: the asset's current manual value. */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId
              and v.assetId in :assetIds
              and v.valueAsOf = (select max(w.valueAsOf) from AssetValue w
                                 where w.householdId = :householdId and w.assetId = v.assetId)
            """)
    List<AssetValue> findLatest(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);

    /** One asset's history, newest first. */
    @Query(
            value =
                    """
                    select v from AssetValue v
                    where v.householdId = :householdId and v.assetId = :assetId
                    order by v.valueAsOf desc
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
            order by v.assetId asc, v.valueAsOf asc
            """)
    List<AssetValue> findHistoryFrom(
            @Param("householdId") UUID householdId, @Param("from") LocalDate from);
}
