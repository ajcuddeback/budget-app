package com.budgetowl.investmove.persistence;

import com.budgetowl.investmove.domain.InvestmentMove;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Money moved between a household's accounts and its investments (V89, #161). Every method names
 * the household, and every table in each query carries its own {@code householdId = :householdId}
 * (ADR-0017); there is no {@code findById}.
 */
public interface InvestmentMoveRepository extends Repository<InvestmentMove, UUID> {

    InvestmentMove saveAndFlush(InvestmentMove move);

    /** Executed at once, so the row it names can be deleted after it in the same flush. */
    @Modifying(flushAutomatically = true)
    @Query("delete from InvestmentMove m where m.id = :id and m.householdId = :householdId")
    int deleteByIdAndHouseholdId(@Param("id") UUID id, @Param("householdId") UUID householdId);

    Optional<InvestmentMove> findByHouseholdIdAndTransactionId(
            UUID householdId, UUID transactionId);

    Optional<InvestmentMove> findByIdAndHouseholdIdAndAssetId(
            UUID id, UUID householdId, UUID assetId);

    boolean existsByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    List<InvestmentMove> findAllByHouseholdIdAndTransactionIdIn(
            UUID householdId, Collection<UUID> transactionIds);

    List<InvestmentMove> findAllByHouseholdIdAndRuleRunId(UUID householdId, UUID ruleRunId);

    /** The chips for a page of ledger rows: one query for the page, never one per row. */
    @Query(
            """
            select new com.budgetowl.investmove.persistence.MoveLink(
                       m.transactionId, m.id, m.assetId, s.name, m.kind, m.recordedTransaction)
            from InvestmentMove m
            join Asset s on s.id = m.assetId
            where m.householdId = :householdId
              and s.householdId = :householdId
              and m.transactionId in :transactionIds
            """)
    List<MoveLink> findLinks(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /** One investment's moves, newest first; the caller's page bounds it. */
    @Query(
            """
            select new com.budgetowl.investmove.persistence.MoveRow(
                       m.id, m.transactionId, t.date, t.amount, t.accountId, a.name, m.kind,
                       m.recordedTransaction, m.filedBy, t.externalId, m.valueEntryId,
                       m.cashEntryId, m.createdAt)
            from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            join Account a on a.id = t.accountId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and a.householdId = :householdId
              and m.assetId = :assetId
            order by t.date desc, m.createdAt desc, m.id desc
            """)
    List<MoveRow> findRows(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            Pageable pageable);

    /** How many moves an investment has. */
    long countByHouseholdIdAndAssetId(UUID householdId, UUID assetId);

    /** The investments an import's rows are filed to: an undo locks them before any account. */
    @Query(
            """
            select distinct m.assetId
            from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and t.importBatchId = :batchId
            """)
    List<UUID> findAssetIdsFiledFromBatch(
            @Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /** Every move of one investment dated on or before {@code to}: its day and its amount. */
    @Query(
            """
            select new com.budgetowl.investmove.persistence.MovedAmount(
                       m.id, t.date, t.amount, m.valueEntryId)
            from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and m.assetId = :assetId
              and t.date <= :to
            """)
    List<MovedAmount> findAmounts(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("to") LocalDate to);

    /** The moves of one investment that own a value entry: the chain {@code ValueChain} keeps. */
    @Query(
            """
            select new com.budgetowl.investmove.persistence.MovedAmount(
                       m.id, t.date, t.amount, m.valueEntryId)
            from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and m.assetId = :assetId
              and m.valueEntryId is not null
            """)
    List<MovedAmount> findValueEntries(
            @Param("householdId") UUID householdId, @Param("assetId") UUID assetId);

    /**
     * A row of the bank's, in this account, of this signed amount and within the dates, already
     * filed to this investment: the same money, if a member then starts it from the investment.
     */
    @Query(
            """
            select m from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and m.assetId = :assetId
              and t.accountId = :accountId
              and t.amount = :amount
              and t.externalId like 'sfin1:%'
              and t.date >= :from and t.date <= :to
            """)
    List<InvestmentMove> findBankRowsFiled(
            @Param("householdId") UUID householdId,
            @Param("assetId") UUID assetId,
            @Param("accountId") UUID accountId,
            @Param("amount") java.math.BigDecimal amount,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Whether anything else already owns or uses this row: a plan item of any kind, a holding's
     * purchase or sale, a card payment. Such a row is that item's money, so it cannot also be money
     * moved to an investment.
     */
    @Query(
            """
            select count(t) from Transaction t
            where t.householdId = :householdId
              and t.id = :transactionId
              and (t.cardPaymentGroupId is not null
                   or exists (select 1 from DebtPayment p
                              where p.householdId = :householdId
                                and p.planLinkTransactionId = t.id)
                   or exists (select 1 from MetalEntry x
                              where x.householdId = :householdId and x.transactionId = t.id)
                   or exists (select 1 from CardItemPayment c
                              where c.householdId = :householdId
                                and (c.itemId = t.id or c.paymentId = t.id))
                   or
            """
                    + com.budgetowl.period.persistence.PeriodLedgerRepository.OWNED
                    + ")")
    long countOwnedElsewhere(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
