package com.budgetowl.bankmatch.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Synced bank rows nothing has used yet. Every method names a household. */
public interface BankRowRepository extends Repository<Transaction, UUID> {

    /**
     * Rule 30's "synced, unattached" row: from a bank, in this account, this exact signed amount,
     * in the date window, not a transfer leg (which also excludes card payments and their groups),
     * not a balance correction, and linked by no plan item of any kind.
     */
    String UNATTACHED =
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.externalId like 'sfin1:%'
              and t.amount = :amount
              and t.date >= :from and t.date <= :to
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and not exists (select 1 from DebtPayment p
                              where p.householdId = :householdId
                                and p.planLinkTransactionId = t.id)
              and not exists (select 1 from MetalEntry x
                              where x.householdId = :householdId and x.transactionId = t.id)
              and not\s
            """
                    + PeriodLedgerRepository.OWNED;

    @Query(UNATTACHED + " order by t.date asc, t.id asc")
    List<Transaction> unattached(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("amount") BigDecimal amount,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);
}
