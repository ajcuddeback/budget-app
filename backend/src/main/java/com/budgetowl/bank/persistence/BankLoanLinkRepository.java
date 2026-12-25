package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.BankLoanLink;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Loan links (V87, rule 32b). Every method names the household (ADR-0017). */
public interface BankLoanLinkRepository extends Repository<BankLoanLink, UUID> {

    BankLoanLink saveAndFlush(BankLoanLink link);

    /** At once, so a bank account or debt it frees can be linked again in the same save. */
    @Modifying(flushAutomatically = true)
    @Query("delete from BankLoanLink l where l.id = :id and l.householdId = :householdId")
    void remove(@Param("householdId") UUID householdId, @Param("id") UUID id);

    Optional<BankLoanLink> findByIdAndHouseholdId(UUID id, UUID householdId);

    /** The id alone, so the link is first read after its connection is locked. */
    @Query(
            """
            select l.connectionId from BankLoanLink l
            where l.id = :id and l.householdId = :householdId
            """)
    Optional<UUID> findConnectionId(@Param("householdId") UUID householdId, @Param("id") UUID id);

    @Query(
            """
            select l from BankLoanLink l
            where l.householdId = :householdId
            order by l.debtId asc
            """)
    List<BankLoanLink> findAllByHouseholdId(@Param("householdId") UUID householdId);

    @Query(
            """
            select l from BankLoanLink l
            where l.householdId = :householdId
              and l.connectionId = :connectionId
            order by l.debtId asc
            """)
    List<BankLoanLink> findAllOfConnection(
            @Param("householdId") UUID householdId, @Param("connectionId") UUID connectionId);

    /** The link that keeps a debt's balance, if any: what the debt page names (rule 32b). */
    Optional<BankLoanLink> findByDebtIdAndHouseholdId(UUID debtId, UUID householdId);
}
