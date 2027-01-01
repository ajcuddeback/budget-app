package com.budgetowl.bill.persistence;

import com.budgetowl.bill.domain.BillOccurrence;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * The occurrences a household has actually recorded something against.
 *
 * <p><b>There are far fewer rows here than there are occurrences.</b> Most of an occurrence's life
 * is spent projected rather than stored (ADR-0032), so an empty result for a period is not an
 * absence of bills — it means nobody has touched that month, which reads identically to every
 * occurrence still being {@code DUE}. {@code BillService} is where that equivalence lives.
 */
public interface BillOccurrenceRepository extends Repository<BillOccurrence, UUID> {

    BillOccurrence saveAndFlush(BillOccurrence occurrence);

    /** Forgets what was recorded. The period goes back to reading as its projection. */
    void delete(BillOccurrence occurrence);

    /**
     * The dates an automatic mark, or Needs you's Mark paid (the review of 993b8a2f, N3), paid with
     * a row while holding the debt's pay-down back for a payment logged by hand (V95, #176), with
     * no debt payment answering them: what Needs you asks about, with no period (the review of
     * 84ae9df9, M3), and what deleting that hand payment records. {@code billId} null for every
     * bill. Newest first.
     */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and (:billId is null or o.billId = :billId)
              and o.debtPaymentHeld = true
              and o.status = com.budgetowl.bill.domain.OccurrenceStatus.PAID
              and o.statusSource in (com.budgetowl.bill.domain.StatusSource.AUTO_MATCHED,
                                     com.budgetowl.bill.domain.StatusSource.MANUAL)
              and o.transactionId is not null
              and not exists (
                  select 1 from DebtPayment p
                  where p.householdId = o.householdId and p.billOccurrenceId = o.id)
            order by o.dueDate desc, o.id asc
            """)
    List<BillOccurrence> findDebtPaymentHeld(
            @Param("householdId") UUID householdId, @Param("billId") UUID billId);

    /**
     * {@link #findDebtPaymentHeld} for one bill, as values: what the database holds now, never an
     * occurrence this transaction already read. An entity query would hand back the instance in the
     * persistence context with the state it was first read in, so a mark committed since (its row
     * and its hold) would be invisible to the check made under the debt's lock (the security review
     * of de30c0e5, N4).
     */
    @Query(
            """
            select new com.budgetowl.bill.persistence.HeldBillDate(o.dueDate, o.transactionId)
            from BillOccurrence o
            where o.householdId = :householdId
              and o.billId = :billId
              and o.debtPaymentHeld = true
              and o.status = com.budgetowl.bill.domain.OccurrenceStatus.PAID
              and o.statusSource in (com.budgetowl.bill.domain.StatusSource.AUTO_MATCHED,
                                     com.budgetowl.bill.domain.StatusSource.MANUAL)
              and o.transactionId is not null
              and not exists (
                  select 1 from DebtPayment p
                  where p.householdId = o.householdId and p.billOccurrenceId = o.id)
            order by o.dueDate desc
            """)
    List<HeldBillDate> findDebtPaymentHeldRows(
            @Param("householdId") UUID householdId, @Param("billId") UUID billId);

    /**
     * What is recorded for these bills from {@code fromPeriod} on: a saving-up bill's cycles read
     * every occurrence since its fund's first month (ADR-0093). Bounded by the 50 open funds and
     * the per-bill occurrence cap.
     */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.billId in :billIds
              and o.period >= :fromPeriod
            order by o.dueDate asc, o.id asc
            """)
    List<BillOccurrence> findForBillsSince(
            @Param("householdId") UUID householdId,
            @Param("billIds") Collection<UUID> billIds,
            @Param("fromPeriod") LocalDate fromPeriod);

    /**
     * What saving-up bills' funds covered of payments dated in {@code [from, to)}, one row per
     * category line of the payment (a split row has several), with the line's and the row's
     * amounts: Reports take it off that month's spending in proportion (D11, N5).
     */
    @Query(
            """
            select new com.budgetowl.bill.persistence.CoveredPayment(
                       o.id, o.billId, o.fundCovered, t.date, l.categoryId, l.amount, t.amount)
            from BillOccurrence o, com.budgetowl.transaction.domain.Transaction t,
                 com.budgetowl.transaction.domain.TransactionCategoryLine l
            where o.householdId = :householdId
              and t.householdId = :householdId
              and l.householdId = :householdId
              and t.id = o.transactionId
              and l.transactionId = t.id
              and o.fundCovered is not null
              and o.fundCovered > 0
              and o.status = com.budgetowl.bill.domain.OccurrenceStatus.PAID
              and t.date >= :from and t.date < :to
            order by o.id asc, l.id asc
            """)
    List<CoveredPayment> findCoveredPayments(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * The occurrence whose move back from savings is this row or its transfer's other leg (D10): it
     * owns that movement (M2).
     */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.fundMoveTransactionId in :transactionIds
            """)
    List<BillOccurrence> findByFundMove(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /**
     * The bank's (or a left-behind) transfer from savings into {@code intoId} of exactly {@code
     * amount}, dated in the window, that nothing owns: no move back, bill payment, goal
     * contribution, debt payment, envelope entry, paycheck, cash back or investment move, on either
     * leg (N8; the security review of 93a31058, M3). The arriving legs, oldest first.
     */
    @Query(
            """
            select t from com.budgetowl.transaction.domain.Transaction t,
                          com.budgetowl.transaction.domain.Transaction o
            where t.householdId = :householdId
              and o.householdId = :householdId
              and t.transferGroupId = o.transferGroupId
              and t.id <> o.id
              and t.accountId = :intoId
              and o.accountId = :savingsId
              and t.amount = :amount
              and t.date between :from and :to
              and not exists (select 1 from BillOccurrence b
                              where b.householdId = :householdId
                                and (b.fundMoveTransactionId = t.id
                                     or b.fundMoveTransactionId = o.id
                                     or b.transactionId = t.id
                                     or b.transactionId = o.id))
              and not exists (select 1 from com.budgetowl.goal.domain.GoalContribution c
                              where c.householdId = :householdId
                                and (c.transactionId = t.id or c.transactionId = o.id))
              and not exists (select 1 from DebtPayment d
                              where d.householdId = :householdId
                                and (d.transactionId = t.id or d.transactionId = o.id))
              and not exists (select 1 from EnvelopeEntry e
                              where e.householdId = :householdId
                                and (e.transactionId = t.id or e.transactionId = o.id))
              and not exists (select 1 from IncomeReceipt r
                              where r.householdId = :householdId
                                and (r.transactionId = t.id or r.transactionId = o.id))
              and not exists (select 1 from CardCashBack k
                              where k.householdId = :householdId
                                and (k.transactionId = t.id or k.transactionId = o.id))
              and not exists (select 1 from InvestmentMove v
                              where v.householdId = :householdId
                                and (v.transactionId = t.id or v.transactionId = o.id))
            order by t.date asc, t.id asc
            """)
    List<com.budgetowl.transaction.domain.Transaction> findUnownedMoves(
            @Param("householdId") UUID householdId,
            @Param("savingsId") UUID savingsId,
            @Param("intoId") UUID intoId,
            @Param("amount") java.math.BigDecimal amount,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Everything recorded for one month, for every bill at once.
     *
     * <p>Batched deliberately: the Bills &amp; Income page asks about a whole month, and one query
     * per bill would be an N+1 on the only screen this feature has.
     */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.period = :period
            order by o.dueDate asc, o.id asc
            """)
    List<BillOccurrence> findForPeriod(
            @Param("householdId") UUID householdId, @Param("period") LocalDate period);

    /**
     * One recorded occurrence by its own id.
     *
     * <p>Added for the debt slice: a debt payment may name the occurrence that wrote it ({@code
     * debt_payments.bill_occurrence_id}), and an id arriving in a request body is a lookup key that
     * has to be resolved through the household before anything references it (ADR-0017). The
     * occurrence routes themselves still address the natural key {@code (billId, dueDate)} — see
     * {@link #findOne} — because that URL is valid before a row exists at it.
     */
    Optional<BillOccurrence> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * How many rows one bill has.
     *
     * <p>Scoped on the household as well as the bill, as everything here is, although the bill was
     * already resolved against the household before this is called.
     */
    @Query(
            """
            select count(o) from BillOccurrence o
            where o.householdId = :householdId
              and o.billId = :billId
            """)
    long countForBill(@Param("householdId") UUID householdId, @Param("billId") UUID billId);

    /**
     * The row for one bill on one due date, if anybody has recorded one.
     *
     * <p>{@code (billId, dueDate)} is the occurrence's real identity — see {@code
     * ux_bill_occurrences_bill_due_date}. The household id is still a parameter, and the bill's own
     * household is still checked before this is called: an id in a path is a lookup key.
     */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.billId = :billId
              and o.dueDate = :dueDate
            """)
    Optional<BillOccurrence> findOne(
            @Param("householdId") UUID householdId,
            @Param("billId") UUID billId,
            @Param("dueDate") LocalDate dueDate);

    /** The bill of the occurrence this transaction pays, bare, to lock it before touching it. */
    @Query(
            """
            select o.billId from BillOccurrence o
            where o.householdId = :householdId
              and o.transactionId = :transactionId
            """)
    Optional<UUID> findBillIdByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /** The id of the occurrence this transaction pays, bare, for the same reason. */
    @Query(
            """
            select o.id from BillOccurrence o
            where o.householdId = :householdId
              and o.transactionId = :transactionId
            """)
    Optional<UUID> findIdByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * The transaction an occurrence is linked to, as a bare id: read before the bill is locked, so
     * no occurrence entity is cached from before the lock and read stale after it.
     */
    @Query(
            """
            select o.transactionId from BillOccurrence o
            where o.householdId = :householdId
              and o.billId = :billId
              and o.dueDate = :dueDate
              and o.transactionId is not null
            """)
    Optional<UUID> findLinkedTransactionId(
            @Param("householdId") UUID householdId,
            @Param("billId") UUID billId,
            @Param("dueDate") LocalDate dueDate);

    /**
     * The occurrence each of these transactions pays, for the ledger's chips. One query per page.
     */
    @Query(
            """
            select new com.budgetowl.bill.persistence.PayingOccurrence(
                o.transactionId, b.id, b.name, o.dueDate)
            from BillOccurrence o, Bill b
            where o.householdId = :householdId
              and b.householdId = :householdId
              and b.id = o.billId
              and o.transactionId in :transactionIds
            """)
    List<PayingOccurrence> findPaying(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /** The occurrence this transaction pays, if any. */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.transactionId = :transactionId
            """)
    Optional<BillOccurrence> findByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * What a charge rule settled with a row this import batch wrote, as bare ids, so that undoing
     * the batch can lock each transaction and bill before it touches the occurrence. Transfer legs
     * stay when an import is undone, so they are left out here too.
     */
    @Query(
            """
            select new com.budgetowl.bill.persistence.AutoMatchedLink(o.id, o.billId, o.transactionId)
            from BillOccurrence o, Transaction t
            where o.householdId = :householdId
              and t.householdId = :householdId
              and t.id = o.transactionId
              and t.importBatchId = :batchId
              and t.transferGroupId is null
              and o.statusSource = com.budgetowl.bill.domain.StatusSource.AUTO_MATCHED
            """)
    List<AutoMatchedLink> findAutoMatchedByImportBatch(
            @Param("householdId") UUID householdId, @Param("batchId") UUID batchId);

    /**
     * What these bill dates' moves back from savings are now, as values: what the database holds,
     * never an occurrence this transaction already read ({@link FundMoveState}). An import's undo
     * reads it before its locks and again after the bills' locks, and stops when the two differ.
     */
    @Query(
            """
            select new com.budgetowl.bill.persistence.FundMoveState(
                       o.id, o.fundMoveTransactionId, o.fundMoveRecorded)
            from BillOccurrence o
            where o.householdId = :householdId
              and o.id in :ids
            order by o.id asc
            """)
    List<FundMoveState> findFundMoves(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /** The occurrence a card payment marked paid automatically, if it still stands. */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.cardPaymentTransferGroupId = :transferGroupId
            """)
    Optional<BillOccurrence> findByCardPayment(
            @Param("householdId") UUID householdId, @Param("transferGroupId") UUID transferGroupId);

    /** One bill's recorded rows in one month, for matching a card payment to an occurrence. */
    @Query(
            """
            select o from BillOccurrence o
            where o.householdId = :householdId
              and o.billId = :billId
              and o.period = :period
            order by o.dueDate asc, o.id asc
            """)
    List<BillOccurrence> findForBillInPeriod(
            @Param("householdId") UUID householdId,
            @Param("billId") UUID billId,
            @Param("period") LocalDate period);
}
