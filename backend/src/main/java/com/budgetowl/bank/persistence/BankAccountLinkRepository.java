package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.BankAccountLink;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Account links. Every method names the household (ADR-0017). */
public interface BankAccountLinkRepository extends Repository<BankAccountLink, UUID> {

    BankAccountLink save(BankAccountLink link);

    BankAccountLink saveAndFlush(BankAccountLink link);

    /** At once, so an account or bank account it frees can be linked again in the same save. */
    @Modifying(flushAutomatically = true)
    @Query("delete from BankAccountLink l where l.id = :id and l.householdId = :householdId")
    void remove(@Param("householdId") UUID householdId, @Param("id") UUID id);

    Optional<BankAccountLink> findByIdAndHouseholdId(UUID id, UUID householdId);

    /** The id alone, so the link is first read after its connection is locked. */
    @Query(
            """
            select l.connectionId from BankAccountLink l
            where l.id = :id and l.householdId = :householdId
            """)
    Optional<UUID> findConnectionId(@Param("householdId") UUID householdId, @Param("id") UUID id);

    @Query(
            """
            select l from BankAccountLink l
            where l.householdId = :householdId
            order by l.accountId asc
            """)
    List<BankAccountLink> findAllByHouseholdId(@Param("householdId") UUID householdId);

    @Query(
            """
            select l from BankAccountLink l
            where l.householdId = :householdId
              and l.connectionId = :connectionId
            order by l.accountId asc
            """)
    List<BankAccountLink> findAllOfConnection(
            @Param("householdId") UUID householdId, @Param("connectionId") UUID connectionId);

    List<BankAccountLink> findAllByHouseholdIdAndAccountIdIn(
            UUID householdId, Collection<UUID> accountIds);
}
