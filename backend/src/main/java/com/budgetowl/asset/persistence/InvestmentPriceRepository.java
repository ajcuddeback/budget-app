package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.InvestmentPrice;
import com.budgetowl.asset.domain.InvestmentSource;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Prices of investment positions, typed or from the bank (#99). Every method takes a household. */
public interface InvestmentPriceRepository extends Repository<InvestmentPrice, UUID> {

    InvestmentPrice saveAndFlush(InvestmentPrice price);

    @Query(
            """
            select p from InvestmentPrice p
            where p.householdId = :householdId and p.positionId = :positionId
              and p.priceDate = :day and p.source = :source
            """)
    Optional<InvestmentPrice> findOnDay(
            @Param("householdId") UUID householdId,
            @Param("positionId") UUID positionId,
            @Param("day") LocalDate day,
            @Param("source") InvestmentSource source);

    @Query(
            """
            select count(p) from InvestmentPrice p
            where p.householdId = :householdId and p.positionId = :positionId
              and p.source = com.budgetowl.asset.domain.InvestmentSource.MANUAL
            """)
    long countManual(@Param("householdId") UUID householdId, @Param("positionId") UUID positionId);

    /** Every price of these investments' positions, for their value by the day. */
    @Query(
            """
            select p from InvestmentPrice p
            where p.householdId = :householdId and p.assetId in :assetIds
            order by p.positionId asc, p.priceDate asc
            """)
    List<InvestmentPrice> findAllForAssets(
            @Param("householdId") UUID householdId, @Param("assetIds") Collection<UUID> assetIds);
}
