package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.BankInvestmentLink;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Investment links (V75, rule 32a). Every method names the household (ADR-0017). */
public interface BankInvestmentLinkRepository extends Repository<BankInvestmentLink, UUID> {

    BankInvestmentLink saveAndFlush(BankInvestmentLink link);

    /** At once, so a bank account or investment it frees can be linked again in the same save. */
    @Modifying(flushAutomatically = true)
    @Query("delete from BankInvestmentLink l where l.id = :id and l.householdId = :householdId")
    void remove(@Param("householdId") UUID householdId, @Param("id") UUID id);

    Optional<BankInvestmentLink> findByIdAndHouseholdId(UUID id, UUID householdId);

    /** The id alone, so the link is first read after its connection is locked. */
    @Query(
            """
            select l.connectionId from BankInvestmentLink l
            where l.id = :id and l.householdId = :householdId
            """)
    Optional<UUID> findConnectionId(@Param("householdId") UUID householdId, @Param("id") UUID id);

    @Query(
            """
            select l from BankInvestmentLink l
            where l.householdId = :householdId
            order by l.assetId asc
            """)
    List<BankInvestmentLink> findAllByHouseholdId(@Param("householdId") UUID householdId);

    @Query(
            """
            select l from BankInvestmentLink l
            where l.householdId = :householdId
              and l.connectionId = :connectionId
            order by l.assetId asc
            """)
    List<BankInvestmentLink> findAllOfConnection(
            @Param("householdId") UUID householdId, @Param("connectionId") UUID connectionId);
}
