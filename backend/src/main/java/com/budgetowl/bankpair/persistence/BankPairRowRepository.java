package com.budgetowl.bankpair.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * The synced rows the matcher may pair (ADR-0082). Every method names a household.
 *
 * <p>Rule 30's <em>unattached</em> row, and more: from a bank ({@code sfin1:}), not a transfer leg,
 * not a balance correction, not reconciled, linked by no plan item of any kind ({@link
 * PeriodLedgerRepository#OWNED}, a debt payment's plan link, a metal entry), not a card item any
 * payment has paid part of, not in an open "Same one?" question, and not answered about.
 */
public interface BankPairRowRepository extends Repository<Transaction, UUID> {

    /**
     * <b>A row in a split is never a candidate</b> (#96): pairing one would break {@code
     * ck_transaction_splits_add_up} at commit. Splits are not on this branch's base, so this is the
     * one place to wire it when they merge, as {@code and not exists (select 1 from
     * TransactionSplit s where s.householdId = :householdId and s.transactionId = t.id)} (the split
     * entity's own names). Until then no row is in a split, and it adds nothing.
     */
    String NOT_IN_A_SPLIT = "";

    String CANDIDATES =
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.accountId in :accountIds
              and t.externalId like 'sfin1:%'
              and t.date >= :from
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.status <> com.budgetowl.transaction.domain.TransactionStatus.RECONCILED
              and not exists (select 1 from DebtPayment p
                              where p.householdId = :householdId
                                and p.planLinkTransactionId = t.id)
              and not exists (select 1 from MetalEntry x
                              where x.householdId = :householdId and x.transactionId = t.id)
              and not exists (select 1 from CardItemPayment a
                              where a.householdId = :householdId and a.itemId = t.id)
              and not exists (select 1 from PendingMatch m
                              where m.householdId = :householdId
                                and (m.resemblesTransactionId = t.id
                                     or m.writtenTransactionId = t.id
                                     or m.recordedTransactionId = t.id))
              and not exists (select 1 from BankRowAnswer r
                              where r.householdId = :householdId and r.transactionId = t.id)
            """
                    + NOT_IN_A_SPLIT
                    + " and not "
                    + PeriodLedgerRepository.OWNED;

    @Query(CANDIDATES + " order by t.date asc, t.id asc")
    List<Transaction> candidates(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("from") LocalDate from);

    /**
     * Which of these rows are still candidates, read again after they are locked: whoever held a
     * row's lock has committed, so a link made meanwhile is visible here.
     */
    @Query(CANDIDATES + " and t.id in :ids")
    List<Transaction> stillCandidates(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("from") LocalDate from,
            @Param("ids") Collection<UUID> ids);
}
