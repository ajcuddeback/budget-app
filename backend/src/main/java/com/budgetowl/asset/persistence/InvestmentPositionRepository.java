package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.InvestmentPosition;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Investment positions (#99). Every method takes a {@code householdId}. */
public interface InvestmentPositionRepository extends Repository<InvestmentPosition, UUID> {

    InvestmentPosition saveAndFlush(InvestmentPosition position);

    void delete(InvestmentPosition position);

    /** One position of one investment of one household; any other combination is empty. */
    Optional<InvestmentPosition> findByIdAndHouseholdIdAndAssetId(
            UUID id, UUID householdId, UUID assetId);

    long countByHouseholdIdAndAssetId(UUID householdId, UUID assetId);

    /** One investment's positions: cash last, then by ticker. */
    @Query(
            """
            select p from InvestmentPosition p
            where p.householdId = :householdId and p.assetId = :assetId
            order by case when p.symbol is null then 1 else 0 end, p.symbol asc, p.id asc
            """)
    List<InvestmentPosition> findAllForAsset(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);

    /** These investments' positions. Bounded by 100 assets of 200 positions. */
    @Query(
            """
            select p from InvestmentPosition p
            where p.householdId = :householdId and p.assetId in :assetIds
            order by p.assetId asc, p.symbol asc, p.id asc
            """)
    List<InvestmentPosition> findAllForAssets(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);

    @Query(
            """
            select p from InvestmentPosition p
            where p.householdId = :householdId and p.assetId = :assetId and p.symbol = :symbol
            """)
    Optional<InvestmentPosition> findBySymbol(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("symbol") String symbol);

    @Query(
            """
            select p from InvestmentPosition p
            where p.householdId = :householdId and p.assetId = :assetId
              and p.type = com.budgetowl.asset.domain.SecurityType.CASH
            """)
    Optional<InvestmentPosition> findCash(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);
}
