package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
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

    /** Saved with the transaction's next flush. */
    AssetValue save(AssetValue value);

    /** One asset's entries of one source dated on or after {@code from}, oldest first (#151). */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
              and v.source = :source and v.valueAsOf >= :from
            order by v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValue> findOfSourceFrom(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("source") AssetValueSource source,
            @Param("from") LocalDate from);

    /** The days on or after {@code from} that hold a typed value: a curve skips them (#151). */
    @Query(
            """
            select v.valueAsOf from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
              and v.source = com.budgetowl.asset.domain.AssetValueSource.MANUAL
              and v.valueAsOf >= :from
            """)
    List<LocalDate> findManualDaysFrom(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("from") LocalDate from);

    /** The household's latest typed values for an asset, newest first: the first is the one. */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
              and v.source = com.budgetowl.asset.domain.AssetValueSource.MANUAL
            order by v.valueAsOf desc, v.createdAt desc
            """)
    List<AssetValue> findManualNewestFirst(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            Pageable pageable);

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

    /**
     * The bank's value of an investment for a day (#99): at most one, by ux_asset_values_bank_day.
     */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
              and v.valueAsOf = :valueAsOf and v.source = com.budgetowl.asset.domain.AssetValueSource.BANK
            """)
    Optional<AssetValue> findBankOnDay(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("valueAsOf") LocalDate valueAsOf);

    /**
     * An asset's entries from one source, oldest first, ties by created. A home's typed values and
     * its index estimates are read apart (ADR-0072).
     */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId and v.source = :source
            order by v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValue> findBySource(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("source") AssetValueSource source);

    /**
     * Every entry of one asset, oldest first, ties by created: the order every reader takes them in
     * (#161, money moved works its entries out from this).
     */
    @Query(
            """
            select v from AssetValue v
            where v.householdId = :householdId and v.assetId = :assetId
            order by v.valueAsOf asc, v.createdAt asc, v.id asc
            """)
    List<AssetValue> findAllOrdered(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);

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

    /** Every entry of these assets, oldest first, ties by created. A projection, not entities. */
    @Query(
            """
            select new com.budgetowl.asset.persistence.AssetValueRow(
                v.assetId, v.valueAsOf, v.value, v.createdAt)
            from AssetValue v
            where v.householdId = :householdId and v.assetId in :assetIds
            order by v.assetId asc, v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValueRow> findRows(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);

    /**
     * The same from a day on, plus each asset's latest entries before it: the value in effect at
     * the start of a range. The bound is in the query, so a short range reads a short history.
     */
    @Query(
            """
            select new com.budgetowl.asset.persistence.AssetValueRow(
                v.assetId, v.valueAsOf, v.value, v.createdAt)
            from AssetValue v
            where v.householdId = :householdId and v.assetId in :assetIds
              and (v.valueAsOf >= :from
                   or v.valueAsOf = (select max(w.valueAsOf) from AssetValue w
                                     where w.householdId = :householdId
                                       and w.assetId = v.assetId
                                       and w.valueAsOf < :from))
            order by v.assetId asc, v.valueAsOf asc, v.createdAt asc
            """)
    List<AssetValueRow> findRowsFrom(
            @Param("householdId") UUID householdId,
            @Param("assetIds") Collection<UUID> assetIds,
            @Param("from") LocalDate from);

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
