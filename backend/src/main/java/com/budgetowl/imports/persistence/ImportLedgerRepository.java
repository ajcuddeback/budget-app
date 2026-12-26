package com.budgetowl.imports.persistence;

import com.budgetowl.transaction.domain.Transaction;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * What import needs to read from, and write to, the ledger.
 *
 * <p>A repository of its own rather than more methods on {@code TransactionRepository}, so the
 * queries import depends on are in one place and are reviewed with it. Every method takes the
 * {@code householdId}, or the entity — {@code ArchitectureTest} reads the query text to check the
 * household is actually filtered on, not merely accepted.
 */
public interface ImportLedgerRepository extends Repository<Transaction, UUID> {

    Transaction save(Transaction transaction);

    /** Flushes every pending insert too, so a unique-index race surfaces inside the service. */
    Transaction saveAndFlush(Transaction transaction);

    /** The rows already carrying one of these {@code external_id}s: tier-1 duplicates. */
    @Query(
            """
            select new com.budgetowl.imports.persistence.ImportedRow(t.id, t.externalId)
            from Transaction t
            where t.householdId = :householdId
              and t.externalId in :externalIds
            """)
    List<ImportedRow> findImported(
            @Param("householdId") UUID householdId,
            @Param("externalIds") Collection<String> externalIds);

    /**
     * Every row in one account between two dates, whatever its origin — chiefly ones typed by hand,
     * which have no {@code external_id} and can never be a tier-1 duplicate. Transfer legs are
     * included on purpose: a transfer typed through "Move money" often reappears on the statement.
     */
    @Query(
            """
            select new com.budgetowl.imports.persistence.LedgerRow(t.id, t.date, t.amount)
            from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
              and t.balanceCorrection = false
              and t.date >= :from
              and t.date <= :to
            order by t.date asc, t.createdAt asc, t.id asc
            """)
    List<LedgerRow> findInAccountBetween(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /** How many rows an undo would remove: the batch's, except transfer legs (decision 5). */
    @Query(
            """
            select count(t) from Transaction t
            where t.householdId = :householdId
              and t.importBatchId = :batchId
              and t.transferGroupId is null
            """)
    long countRemovable(@Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /** The rows an undo would remove, by id: what money moved must take back first (#161). */
    @Query(
            """
            select t.id from Transaction t
            where t.householdId = :householdId
              and t.importBatchId = :batchId
              and t.transferGroupId is null
            """)
    List<UUID> findRemovableIds(
            @Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /**
     * Undo: the batch's rows that are not transfer legs. A row since paired into a transfer stays,
     * because removing one leg would leave money that left one account and arrived nowhere.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            """
            delete from Transaction t
            where t.householdId = :householdId
              and t.importBatchId = :batchId
              and t.transferGroupId is null
            """)
    int deleteRemovable(@Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /**
     * The lump sums a bank line already paid (#65, tier 1): by the line's {@code external_id}, from
     * this account. The id returned is the group's, not a transaction's.
     */
    @Query(
            """
            select new com.budgetowl.imports.persistence.ImportedRow(g.id, g.externalId)
            from CardPaymentGroup g
            where g.householdId = :householdId
              and g.fromAccountId = :accountId
              and g.externalId in :externalIds
            """)
    List<ImportedRow> findImportedGroups(
            @Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId,
            @Param("externalIds") Collection<String> externalIds);

    /** What these recorded rows are, for the ones a statement line resembles. */
    @Query(
            """
            select new com.budgetowl.imports.persistence.LedgerDetail(
                       t.id, t.payeeId, p.name, t.status, t.transferGroupId,
                       (t.externalId is not null), (t.importBatchId is not null),
                       (select count(a) from CardItemPayment a
                         where a.householdId = :householdId
                           and (a.itemId = t.id or a.paymentId = t.id)),
                       (select count(n) from EnvelopeEntry n
                         where n.householdId = :householdId and n.transactionId = t.id),
                       (select count(m) from MetalEntry m
                         where m.householdId = :householdId and m.transactionId = t.id),
                       (select count(s) from Asset s
                         where s.householdId = :householdId and s.soldTransactionId = t.id))
            from Transaction t
            left join Payee p on p.id = t.payeeId and p.householdId = :householdId
            where t.householdId = :householdId
              and t.id in :ids
            """)
    List<LedgerDetail> details(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /**
     * Rows that could be paired (rule 12) with a statement line: money one way in these accounts
     * between two dates, not yet half of a transfer, and none of the rows pairing refuses: one
     * logged against an envelope or a bill, recorded by a goal contribution, a card's cash back
     * (#148; offering one failed the whole import's commit), or a row a debt payment names (#170).
     * Each is locked and read again before it is used.
     *
     * @param positive true for money in, false for money out
     */
    @Query(
            """
            select new com.budgetowl.imports.persistence.PairCandidate(
                       t.id, t.accountId, t.date, t.amount)
            from Transaction t
            where t.householdId = :householdId
              and t.accountId in :accountIds
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and ((:positive = true and t.amount > 0) or (:positive = false and t.amount < 0))
              and t.date >= :from
              and t.date <= :to
              and not exists (select 1 from EnvelopeEntry n
                               where n.householdId = :householdId and n.transactionId = t.id)
              and not exists (select 1 from BillOccurrence b
                               where b.householdId = :householdId and b.transactionId = t.id)
              and not exists (select 1 from GoalContribution g
                               where g.householdId = :householdId and g.transactionId = t.id
                                 and g.recordedTransaction = true)
              and not exists (select 1 from CardCashBack k
                               where k.householdId = :householdId and k.transactionId = t.id)
              and not exists (select 1 from InvestmentMove v
                               where v.householdId = :householdId and v.transactionId = t.id)
              and not exists (select 1 from DebtPayment p
                               where p.householdId = :householdId and p.transactionId = t.id
                                 and p.recordedTransaction = false)
            order by t.date asc, t.createdAt asc, t.id asc
            """)
    List<PairCandidate> findUnpairedBetween(
            @Param("householdId") UUID householdId,
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("positive") boolean positive,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Gives a recorded row the bank's identity. A bulk statement, because {@code external_id} is
     * never updated through the entity ({@code updatable = false}: nothing else may change it).
     * Neither clears the session nor touches the version: the caller's own changes to the row move
     * it, and the managed copy's {@code external_id} is never read again. Returns 1, or 0 for a row
     * that is not this household's or already has an identity.
     */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            update Transaction t
            set t.externalId = :externalId
            where t.householdId = :householdId and t.id = :id and t.externalId is null
            """)
    int adoptExternalId(
            @Param("householdId") UUID householdId,
            @Param("id") UUID id,
            @Param("externalId") String externalId);

    /** Undo of {@link #adoptExternalId}: a recorded row has no identity of its own before one. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            update Transaction t
            set t.externalId = null
            where t.householdId = :householdId and t.id = :id and t.externalId is not null
            """)
    int releaseExternalId(@Param("householdId") UUID householdId, @Param("id") UUID id);

    /**
     * The transfers an import wrote, as opposed to rows it wrote that someone paired since: a
     * transfer whose two legs both carry the batch.
     */
    @Query(
            """
            select t.transferGroupId from Transaction t
            where t.householdId = :householdId
              and t.importBatchId = :batchId
              and t.transferGroupId is not null
            group by t.transferGroupId
            having count(t) = 2
            order by t.transferGroupId asc
            """)
    List<UUID> findWrittenTransfers(
            @Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /** The account's balance as the ledger has it: opening balance aside, the sum of its rows. */
    @Query(
            """
            select coalesce(sum(t.amount), 0) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :accountId
            """)
    java.math.BigDecimal sumForAccount(
            @Param("householdId") UUID householdId, @Param("accountId") UUID accountId);
}
