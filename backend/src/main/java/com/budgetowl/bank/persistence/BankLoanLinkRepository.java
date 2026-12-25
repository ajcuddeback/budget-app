package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.domain.LoanLinkFlag;
import java.math.BigDecimal;
import java.time.Instant;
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

    /**
     * What the bank last said is owed, written by a sync in the debt's own transaction. A link that
     * is gone (its debt deleted meanwhile) updates no row, and that is not a failure: the sync
     * never holds a loan link's row, so it can neither go stale nor wait on one (ADR-0078 §4).
     *
     * @return the rows updated: one, or none for a link that is gone
     */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            update BankLoanLink l
               set l.bankBalance = :owed, l.balanceAt = :at, l.flag = null, l.updatedAt = :now
             where l.id = :id and l.householdId = :householdId
            """)
    int recordBalance(
            @Param("householdId") UUID householdId,
            @Param("id") UUID id,
            @Param("owed") BigDecimal owed,
            @Param("at") Instant at,
            @Param("now") Instant now);

    /** A sync's flag, written the same way as {@link #recordBalance}. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            update BankLoanLink l
               set l.flag = :flag, l.updatedAt = :now
             where l.id = :id and l.householdId = :householdId
            """)
    int recordFlag(
            @Param("householdId") UUID householdId,
            @Param("id") UUID id,
            @Param("flag") LoanLinkFlag flag,
            @Param("now") Instant now);

    /** The link that keeps a debt's balance, if any: what the debt page names (rule 32b). */
    Optional<BankLoanLink> findByDebtIdAndHouseholdId(UUID debtId, UUID householdId);
}
