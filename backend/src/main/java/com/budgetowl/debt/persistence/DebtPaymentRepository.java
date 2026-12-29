package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.DebtPayment;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * The payments recorded against a household's debts — the audit trail its balances are derived
 * from.
 *
 * <p>Every method takes a {@code householdId} or the entity itself, as everywhere (ADR-0017). The
 * debt id is a second condition and never a substitute for the first: an id in a path is a lookup
 * key, so {@code (householdId, debtId)} is the predicate even though the debt was already resolved
 * against the household before any of this is called.
 *
 * <p><b>The history pages in the query</b>, not in Java. A household with years of records has more
 * payments than one response should carry, which the threat model names as a live finding
 * (docs/features/debt-plan.md). Sorting is {@code paid_date DESC, id DESC}, matching {@code
 * ix_debt_payments_debt_paid_date}: the tiebreak on the id is what stops a page repeating or
 * skipping a row when several payments share a date — which, for a household catching up on a
 * month, is the normal case.
 */
public interface DebtPaymentRepository extends Repository<DebtPayment, UUID> {

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    DebtPayment saveAndFlush(DebtPayment payment);

    void delete(DebtPayment payment);

    /** One payment of one debt, or empty — which is a {@code 404}, whichever part was wrong. */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.id = :paymentId
            """)
    Optional<DebtPayment> findOne(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("paymentId") UUID paymentId);

    /**
     * One debt's history, newest first, one page at a time.
     *
     * <p><b>The second sort key is load-bearing.</b> Several rows routinely share a {@code
     * paidDate} — logging a payment and then confirming the statement that followed it writes two
     * rows dated the same day — and the id is a random {@code UUID}, so ordering by it put them in
     * an arbitrary order. The history's {@code balanceAfter} column is a running figure, so an
     * arbitrary order makes it stop reconciling: the screenshot that found this showed a payment
     * leaving $6,162.62 printed <em>above</em> the correction that had since brought it to the
     * $6,180.00 the headline was reporting.
     *
     * <p>It also made the generated demo fixtures non-deterministic, since every regeneration mints
     * new ids and could flip the two rows.
     *
     * <p>{@code createdAt} is the row's own insertion time, which separates two requests. Rows
     * written inside <b>one</b> transaction still tie, because PostgreSQL's {@code now()} is the
     * transaction's start time — the id then breaks the tie, so the order is at least stable.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
            order by p.paidDate desc, p.createdAt desc, p.id desc
            """)
    Page<DebtPayment> findForDebt(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            Pageable pageable);

    long countByHouseholdIdAndDebtId(UUID householdId, UUID debtId);

    /**
     * The payments that count toward a debt's cap: every row but a bank's corrections, which are at
     * most one a day and must never stop the household logging a payment (rule 32b).
     */
    long countByHouseholdIdAndDebtIdAndFromBankFalse(UUID householdId, UUID debtId);

    /** The bank's correction for a debt's day, if it wrote one (at most one: V87). */
    Optional<DebtPayment> findByHouseholdIdAndDebtIdAndPaidDateAndFromBankTrue(
            UUID householdId, UUID debtId, LocalDate paidDate);

    /** The payment on this debt that names this transaction, if one does. */
    Optional<DebtPayment> findByHouseholdIdAndDebtIdAndTransactionId(
            UUID householdId, UUID debtId, UUID transactionId);

    /** The debt a card payment logged a payment for, if it did: the key for its undo. */
    @Query(
            """
            select p.debtId from DebtPayment p
            where p.householdId = :householdId
              and p.cardPaymentTransferGroupId = :transferGroupId
            """)
    Optional<UUID> findDebtIdLoggedByCardPayment(
            @Param("householdId") UUID householdId, @Param("transferGroupId") UUID transferGroupId);

    /**
     * Deletes the payment a card payment logged. A statement rather than a loaded entity, so it
     * runs now, before the transfer's own rows go, and is no failure when the trigger got there
     * first.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query(
            """
            delete from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.cardPaymentTransferGroupId = :transferGroupId
            """)
    int deleteLoggedByCardPayment(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("transferGroupId") UUID transferGroupId);

    /** The payments a card payment logged, with the card they were paid from, for the history. */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.cardPaymentTransferGroupId in :transferGroupIds
            """)
    List<DebtPayment> findLoggedByCardPayments(
            @Param("householdId") UUID householdId,
            @Param("transferGroupIds") Collection<UUID> transferGroupIds);

    /**
     * Rolls every anchor in the household forward in <b>one</b> query, rather than one query per
     * debt on the two screens that list them all.
     *
     * <p>The join to {@code Debt} is what carries each debt's own anchor date into the predicate,
     * and it is scoped on the household twice over — once per table — so neither side can be the
     * one that leaks.
     *
     * <p><b>On or after the anchor date, and the two exclusions are load-bearing.</b> The anchor is
     * the figure as at the <em>start</em> of its date, so a payment made on that date applies to it
     * — otherwise a household that records a debt from today's statement and then logs the payment
     * it made today watches nothing happen, which is the first thing anybody does.
     *
     * <p>A {@code STATEMENT_CORRECTION} dated exactly on the anchor date is the row that
     * <em>explains</em> where that anchor came from (see {@code DebtService.confirmBalance}), so
     * applying it again would count the statement's disagreement twice. It stands in the history
     * either way, which is the point of recording it rather than adjusting the figure silently.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PrincipalSinceAnchor(
                       p.debtId, sum(p.principal))
            from DebtPayment p, Debt d
            where d.id = p.debtId
              and d.householdId = :householdId
              and p.householdId = :householdId
              and p.paidDate >= d.anchorDate
              and not (p.paidDate = d.anchorDate
                       and p.provenance
                           = com.budgetowl.debt.domain.PaymentProvenance.STATEMENT_CORRECTION)
            group by p.debtId
            """)
    List<PrincipalSinceAnchor> principalPaidSinceAnchor(@Param("householdId") UUID householdId);

    /**
     * One debt's principal paid on or after a date, under the same two exclusions.
     *
     * <p>What a balance confirmation needs: the anchor it writes has to absorb the payments its own
     * date will re-apply, or the confirmed figure and the figure on screen differ by exactly those
     * payments. Null for a debt with none, rather than zero — the caller says what absent means.
     */
    @Query(
            """
            select sum(p.principal) from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.paidDate >= :date
              and not (p.paidDate = :date
                       and p.provenance
                           = com.budgetowl.debt.domain.PaymentProvenance.STATEMENT_CORRECTION)
            """)
    java.math.BigDecimal principalPaidOnOrAfter(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("date") LocalDate date);

    /**
     * What completed weekly check-ins recorded against debts in one currency between two dates. The
     * term next week's figure takes off {@code free(M)} (docs/features/weekly-check-in.md, decision
     * 1). Null for none, rather than zero.
     */
    @Query(
            """
            select sum(p.amount) from DebtPayment p, Debt d
            where d.id = p.debtId
              and d.householdId = :householdId
              and p.householdId = :householdId
              and d.currency = :currency
              and p.provenance = com.budgetowl.debt.domain.PaymentProvenance.CHECK_IN
              and p.paidDate >= :from
              and p.paidDate <= :to
            """)
    java.math.BigDecimal checkInPaymentsBetween(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * The payments recorded against one debt between two dates, reduced to what deciding that
     * month's interest needs (ADR-0043: interest is charged once per debt per calendar month).
     *
     * <p>Every row in the range, whatever it carried: {@code MonthInterest} is the one place that
     * decides which of them books the month, so this query does not pre-judge it. Bounded by {@code
     * DebtService.MAXIMUM_PAYMENTS_PER_DEBT} and served by {@code ix_debt_payments_debt_paid_date}.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.MonthInterestRow(
                       p.id, p.debtId, p.paidDate, p.amount, p.interest, p.provenance)
            from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.paidDate >= :from
              and p.paidDate <= :to
            """)
    List<MonthInterestRow> monthInterestRows(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * The same rows for every debt in the household at once, for the projections: a month whose
     * interest is already booked is not charged it again (ADR-0043).
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.MonthInterestRow(
                       p.id, p.debtId, p.paidDate, p.amount, p.interest, p.provenance)
            from DebtPayment p
            where p.householdId = :householdId
              and p.paidDate >= :from
              and p.paidDate <= :to
            """)
    List<MonthInterestRow> monthInterestRowsForHousehold(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Every payment of every debt in the household, oldest first: what the net worth history reads
     * once to evaluate each debt on each day. Bounded by {@code
     * DebtService.MAXIMUM_PAYMENTS_PER_DEBT} per debt.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PaymentFact(
                       p.id, p.debtId, p.paidDate, p.amount, p.interest, p.principal, p.provenance)
            from DebtPayment p
            where p.householdId = :householdId
            order by p.paidDate asc, p.createdAt asc, p.id asc
            """)
    List<PaymentFact> paymentFacts(@Param("householdId") UUID householdId);

    /**
     * Every month each debt has a payment in, for every debt at once (#176): the months whose
     * minimum the balance estimate does not assume.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PaidMonth(
                       p.debtId, extract(year from p.paidDate), extract(month from p.paidDate))
            from DebtPayment p
            where p.householdId = :householdId
            group by p.debtId, extract(year from p.paidDate), extract(month from p.paidDate)
            """)
    List<PaidMonth> paidMonths(@Param("householdId") UUID householdId);

    /** When each debt was last paid, and how many times, for every debt at once. */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PaymentActivity(
                       p.debtId, max(p.paidDate), count(p))
            from DebtPayment p
            where p.householdId = :householdId
            group by p.debtId
            """)
    List<PaymentActivity> activity(@Param("householdId") UUID householdId);

    /**
     * Whether a transaction already settles a debt payment.
     *
     * <p>{@code ux_debt_payments_transaction_id} is the control — a transaction settles at most one
     * debt payment, ever (ADR-0031's argument) — and this is the look-up that turns the violation
     * into an answer a person can read instead of a {@code 500}.
     */
    @Query(
            """
            select count(p) from DebtPayment p
            where p.householdId = :householdId
              and p.transactionId = :transactionId
              and p.id <> :exceptPaymentId
            """)
    long countOtherPaymentsSettledBy(
            @Param("householdId") UUID householdId,
            @Param("transactionId") UUID transactionId,
            @Param("exceptPaymentId") UUID exceptPaymentId);

    /**
     * Whether a debt payment recorded this transaction (#88). One plan item per recorded
     * transaction: deleting the payment deletes it, so nothing else may be attached to it.
     */
    @Query(
            """
            select count(p) > 0 from DebtPayment p
            where p.householdId = :householdId
              and p.transactionId = :transactionId
              and p.recordedTransaction = true
            """)
    boolean existsRecordedBy(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * The payment each of these rows is the money of, for the ledger's chips (#170): one that wrote
     * the row or names it as its own. One query.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.SettlingPayment(
                p.transactionId, p.id, d.id, d.name, p.recordedTransaction)
            from DebtPayment p, Debt d
            where p.householdId = :householdId
              and d.householdId = :householdId
              and d.id = p.debtId
              and p.transactionId in :transactionIds
            """)
    List<SettlingPayment> findSettling(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /** Whether a payment names this row as its money, recorded by it or linked (#170). */
    boolean existsByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    /** The payments this row is the money of: recorded, linked, or logged by linking it. */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and (p.transactionId = :transactionId
                   or p.planLinkTransactionId = :transactionId)
            """)
    List<DebtPayment> findDatedBy(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * The payment that linking one exact charge logged for one bill occurrence (an attach with
     * {@code recordDebtPayment}, or a check-in's ATTACH answer with one): it names the charge, is
     * linked to the occurrence, and records no transaction of its own (#112).
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.billOccurrenceId = :occurrenceId
              and p.planLinkTransactionId = :transactionId
              and p.transactionId is null
            order by p.id asc
            """)
    List<DebtPayment> findLoggedByLinking(
            @Param("householdId") UUID householdId,
            @Param("occurrenceId") UUID occurrenceId,
            @Param("transactionId") UUID transactionId);

    /**
     * Every payment this bill occurrence logged: it answers the occurrence and records no
     * transaction of its own, so it is the occurrence's to take back when the bill is un-paid
     * (#113, ADR-0045).
     *
     * <p>Never a payment that names a row of its own ({@code transactionId}), nor one that marked
     * the bill when a person logged it on the debt (V93, #176): those are the person's, and the
     * bill was their answer, not their author. Un-paying the bill leaves them standing.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.billOccurrenceId = :occurrenceId
              and p.recordedTransaction = false
              and p.transactionId is null
              and p.markedItsBill = false
              and p.cardPaymentTransferGroupId is null
            order by p.id asc
            """)
    List<DebtPayment> findLoggedForOccurrence(
            @Param("householdId") UUID householdId, @Param("occurrenceId") UUID occurrenceId);

    /** Of {@link #findLoggedForOccurrence}, those that name no transaction yet. */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.billOccurrenceId = :occurrenceId
              and p.planLinkTransactionId is null
              and p.transactionId is null
              and p.recordedTransaction = false
              and p.cardPaymentTransferGroupId is null
            """)
    List<DebtPayment> findUnnamedForOccurrence(
            @Param("householdId") UUID householdId, @Param("occurrenceId") UUID occurrenceId);

    /**
     * Payments somebody logged on this debt that answer no bill occurrence and claim this bill date
     * (V94, V100): the stored claim, whatever the payment's own date, newest first.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.billOccurrenceId is null
              and p.provenance = com.budgetowl.debt.domain.PaymentProvenance.USER_LOGGED
              and p.plannedExtraId is null
              and p.extraPayment = false
              and p.claimedDueDate = :dueDate
            order by p.paidDate desc, p.id asc
            """)
    List<DebtPayment> findClaiming(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("dueDate") LocalDate dueDate);

    /**
     * Payments somebody logged on this debt that answer no bill occurrence, dated in a range,
     * newest first: what may already be the payment a bill is about to record (#113). A check-in's
     * surplus is money on top of the bill, so it is not one of these.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.billOccurrenceId is null
              and p.provenance = com.budgetowl.debt.domain.PaymentProvenance.USER_LOGGED
              and p.paidDate between :from and :to
            order by p.paidDate desc, p.id asc
            """)
    List<DebtPayment> findLoggedOutsideBills(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Payments on this debt that its bill logged when it was marked paid, newest first (#176
     * review, M1): by a statement name, a charge rule, Needs you, Bills' Mark paid or a check-in.
     * Not one a person logged on the debt that only answered the bill (V93): a second hand payment
     * in a month is often an extra, and the person knows they made it.
     *
     * <p>A payment counts for the range when <b>it is dated in it or the bill date it answers
     * is</b> (#176 review, F1): the statement matcher answers a due date up to ten days after the
     * row, so the lender's pull on 29 December pays the 1 January date and is dated 29 December,
     * and January's hand payment must still see it.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.billOccurrenceId is not null
              and p.markedItsBill = false
              and p.cardPaymentTransferGroupId is null
              and (p.paidDate between :from and :to
                   or exists (select 1 from BillOccurrence o
                              where o.id = p.billOccurrenceId
                                and o.householdId = p.householdId
                                and o.dueDate between :from and :to))
            order by p.paidDate desc, p.id asc
            """)
    List<DebtPayment> findLoggedByItsBill(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * The payments this debt's bill logged for one occurrence (BillClaims#billPaymentFor): not one
     * a person logged that marked the bill (V93), nor a card payment's.
     */
    @Query(
            """
            select p from DebtPayment p
            where p.householdId = :householdId
              and p.debtId = :debtId
              and p.billOccurrenceId = :occurrenceId
              and p.markedItsBill = false
              and p.cardPaymentTransferGroupId is null
            order by p.paidDate desc, p.id asc
            """)
    List<DebtPayment> findLoggedByItsBillFor(
            @Param("householdId") UUID householdId,
            @Param("debtId") UUID debtId,
            @Param("occurrenceId") UUID occurrenceId);

    /** The debts of {@link #findLoggedForOccurrence}, bare, to lock before the rows are read. */
    @Query(
            """
            select p.debtId from DebtPayment p
            where p.householdId = :householdId
              and p.billOccurrenceId = :occurrenceId
            """)
    List<UUID> findDebtIdsForOccurrence(
            @Param("householdId") UUID householdId, @Param("occurrenceId") UUID occurrenceId);

    /** Whether any payment, however it was logged, answers this bill occurrence (#127). */
    @Query(
            """
            select count(p) > 0 from DebtPayment p
            where p.householdId = :householdId
              and p.billOccurrenceId = :occurrenceId
            """)
    boolean existsForOccurrence(
            @Param("householdId") UUID householdId, @Param("occurrenceId") UUID occurrenceId);

    /**
     * How much of each planned extra has been paid: the parts of the payments linked to it, for
     * every planned extra of the household at once (ADR-0057).
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PlannedExtraPaid(
                       p.plannedExtraId, sum(p.plannedExtraPart))
            from DebtPayment p
            where p.householdId = :householdId
              and p.plannedExtraId is not null
            group by p.plannedExtraId
            """)
    List<PlannedExtraPaid> plannedExtraPaid(@Param("householdId") UUID householdId);

    /**
     * What the other payments linked to one planned extra already carry: the sum a new link is
     * checked against, taken while the planned extra's row is locked. Null for none.
     */
    @Query(
            """
            select sum(p.plannedExtraPart) from DebtPayment p
            where p.householdId = :householdId
              and p.plannedExtraId = :plannedExtraId
              and p.id <> :exceptPaymentId
            """)
    java.math.BigDecimal plannedExtraPaidExcept(
            @Param("householdId") UUID householdId,
            @Param("plannedExtraId") UUID plannedExtraId,
            @Param("exceptPaymentId") UUID exceptPaymentId);

    /** How many payments are linked to a planned extra: a row with any cannot move or retarget. */
    @Query(
            """
            select count(p) from DebtPayment p
            where p.householdId = :householdId
              and p.plannedExtraId = :plannedExtraId
            """)
    long countLinkedToPlannedExtra(
            @Param("householdId") UUID householdId, @Param("plannedExtraId") UUID plannedExtraId);

    /**
     * What payments dated in a range carry of planned extras, per debt: the current month's already
     * paid, which the projection takes out of what the plan treats as spent from the regular month,
     * because the planned extra accounts for it (ADR-0057).
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.DebtPlannedPart(
                       p.debtId, sum(p.plannedExtraPart))
            from DebtPayment p
            where p.householdId = :householdId
              and p.plannedExtraId is not null
              and p.paidDate >= :from
              and p.paidDate <= :to
            group by p.debtId
            """)
    List<DebtPlannedPart> plannedPartsByDebt(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /** Every payment answering this bill date, however it was logged (0.8.2 review, M1). */
    List<DebtPayment> findAllByHouseholdIdAndBillOccurrenceId(UUID householdId, UUID occurrenceId);
}
