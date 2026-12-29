package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.BillClaims.Answer;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentView;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>"Was your $1,800.00 payment on 3 August the 19 August payment for Mortgage?"</b> (#176, the
 * phase-2 review's possible-claim tier). A payment logged by hand early, outside every bill date's
 * window, <i>may</i> be the next date's. When the bank's row then marks that date paid by itself (a
 * statement name or a charge rule), the bill is marked as usual but no debt payment is logged: an
 * early payment must never turn into a silent second pay-down. Needs you asks instead.
 *
 * <ul>
 *   <li><b>Yes, that was it</b>: the hand payment claims the date ({@code claimed_due_date}, V94).
 *       Nothing is logged; the debt is paid down once. Undo clears the claim.
 *   <li><b>No, this is another one</b>: the automatic payment is logged now, dated on the row,
 *       through the automatic mark's own path ({@code logForPlanLink}). Undo deletes that payment.
 * </ul>
 *
 * <p>Worked out on every read: an occurrence an automatic mark paid with a row while holding the
 * debt's pay-down back (V95), however long ago (the review of 84ae9df9, M3), whose debt is kept by
 * hand and paid by its bill, with no payment answering it and none claiming it, and a hand payment
 * that may. A repeat of either answer is the same answer. Deleting that hand payment, or taking
 * back its claim, records the bank's payment when nothing else may be it, and asks again otherwise
 * ({@code DebtPaymentService}, M2).
 *
 * <p><b>"Your bank paid Mortgage $1,800.00 on 19 August. Record it on Mortgage?"</b> (the review of
 * 993b8a2f): the backstop of one invariant, that <b>a held date with no payment on it is always
 * recorded or asked about, never silent</b>. A held date that no hand payment claims or may claim
 * (deleting the hand payment recorded nothing because the date was not one it claimed, its row also
 * dates a payment of the debt, or it predates this) asks it. <i>Yes, record it</i> logs the bank's
 * payment as No does; <i>No, leave the debt as is</i> records nothing. Either spends the hold, as
 * does any payment logged answering the date, so a payment deleted once never comes back.
 *
 * <p><b>Locks:</b> every answer takes the row, then the debt (the automatic mark's order), and asks
 * again under them before writing (L1). Every id is resolved through the caller's household.
 */
@Service
public class PossibleClaimQuestions {

    private static final Logger log = LoggerFactory.getLogger(PossibleClaimQuestions.class);

    private final MembershipService memberships;
    private final BillOccurrenceRepository occurrences;
    private final BillRepository bills;
    private final PlanLinkDebts debts;
    private final BillClaims claims;
    private final DebtPaymentRepository payments;
    private final DebtPaymentService debtPayments;
    private final TransactionRepository transactions;
    private final Clock clock;

    public PossibleClaimQuestions(
            MembershipService memberships,
            BillOccurrenceRepository occurrences,
            BillRepository bills,
            PlanLinkDebts debts,
            BillClaims claims,
            DebtPaymentRepository payments,
            DebtPaymentService debtPayments,
            TransactionRepository transactions,
            Clock clock) {
        this.memberships = memberships;
        this.occurrences = occurrences;
        this.bills = bills;
        this.debts = debts;
        this.claims = claims;
        this.payments = payments;
        this.debtPayments = debtPayments;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** One question. */
    public record Question(
            UUID occurrenceId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID debtId,
            String debtName,
            UUID paymentId,
            Money paymentAmount,
            LocalDate paymentDate,
            Money rowAmount,
            LocalDate rowDate) {

        /** Ids and dates only. */
        @Override
        public String toString() {
            return "Question[occurrenceId=" + occurrenceId + "]";
        }
    }

    /**
     * "Your bank paid {billName} {rowAmount} on {rowDate}. Record it on {debtName}?" (the review of
     * 993b8a2f): a held date with no payment, that no payment logged by hand claims or may claim.
     */
    public record HeldAsk(
            UUID occurrenceId,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID debtId,
            String debtName,
            Money rowAmount,
            LocalDate rowDate) {

        /** Ids and dates only. */
        @Override
        public String toString() {
            return "HeldAsk[occurrenceId=" + occurrenceId + "]";
        }
    }

    /**
     * Every held date with no payment that the claim question does not ask about, and that no
     * payment logged by hand claims: the backstop of the one invariant, that <b>a held date with no
     * payment on it is always recorded or asked about, never silent</b> (ADR-0086). Newest first.
     * Any member.
     */
    @Transactional(readOnly = true)
    public List<HeldAsk> heldAsks(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        List<HeldAsk> found = new ArrayList<>();
        for (BillOccurrence occurrence : occurrences.findDebtPaymentHeld(household.id(), null)) {
            heldAsk(household, occurrence).ifPresent(found::add);
        }
        return List.copyOf(found);
    }

    /**
     * Yes, record it: the bank's payment is logged on the debt exactly as No logs it (its amount,
     * dated on the row, naming the row, writing no transaction), and the hold is spent. A repeat
     * returns the same payment. Undo is that payment's delete.
     *
     * @return the payment logged
     * @throws NotFoundException for an occurrence not this household's
     * @throws ConflictException {@code conflict} when the date is no longer asked about
     */
    @Transactional
    public UUID record(UUID actorId, UUID occurrenceId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        BillOccurrence occurrence = requireOccurrence(household.id(), occurrenceId);
        UUID row = occurrence.transactionId().orElseThrow(PossibleClaimQuestions::notAsked);
        // The row, then the debt: No's order, the automatic mark's.
        TransactionLocks.lockInOrder(transactions, household.id(), List.of(row));
        Optional<DebtPayment> already =
                payments.findLoggedForOccurrence(household.id(), occurrence.id()).stream()
                        .filter(found -> row.equals(found.planLinkTransactionId().orElse(null)))
                        .findFirst();
        if (already.isPresent()) {
            return already.get().id();
        }
        HeldAsk asked = requireHeldAsked(household, occurrence);
        debtPayments.lockInOrder(actorId, List.of(asked.debtId()));
        asked = requireHeldAsked(household, requireOccurrence(household.id(), occurrenceId));
        LocalDate paid =
                HouseholdDay.of(null, clock.instant(), LocalDate.now(clock))
                        .noLaterThanToday(asked.rowDate());
        DebtPaymentView logged =
                debtPayments.logForPlanLink(
                        actorId,
                        asked.debtId(),
                        new NewDebtPayment(
                                paid,
                                asked.rowAmount().amount().toPlainString(),
                                null,
                                occurrence.id(),
                                null,
                                null),
                        household.baseCurrency(),
                        row);
        if (logged == null) {
            throw new ConflictException(ErrorCode.CONFLICT, "the debt did not take the payment");
        }
        log.info(
                "the bank's held payment recorded from Needs you householdId={} occurrenceId={}"
                        + " debtId={} byUserId={}",
                household.id(),
                occurrenceId,
                asked.debtId(),
                actorId);
        return logged.id();
    }

    /**
     * No, leave the debt as is: the hold is spent and nothing is recorded; the bill stays paid by
     * the bank's row. A repeat is the same answer.
     *
     * @throws NotFoundException for an occurrence not this household's
     * @throws ConflictException {@code conflict} when the date is asked about some other way, or a
     *     payment already answers it
     */
    @Transactional
    public void leave(UUID actorId, UUID occurrenceId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        BillOccurrence occurrence = requireOccurrence(household.id(), occurrenceId);
        if (!occurrence.debtPaymentHeld()) {
            if (payments.existsForOccurrence(household.id(), occurrence.id())) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "a payment on the debt already answers this date");
            }
            // The same answer again.
            return;
        }
        UUID row = occurrence.transactionId().orElseThrow(PossibleClaimQuestions::notAsked);
        TransactionLocks.lockInOrder(transactions, household.id(), List.of(row));
        HeldAsk asked = requireHeldAsked(household, occurrence);
        debtPayments.lockInOrder(actorId, List.of(asked.debtId()));
        occurrence = requireOccurrence(household.id(), occurrenceId);
        requireHeldAsked(household, occurrence);
        occurrence.debtPaymentHeld(false);
        occurrences.saveAndFlush(occurrence);
        log.info(
                "the bank's held payment left off the debt from Needs you householdId={}"
                        + " occurrenceId={} debtId={} byUserId={}",
                household.id(),
                occurrenceId,
                asked.debtId(),
                actorId);
    }

    private HeldAsk requireHeldAsked(Household household, BillOccurrence occurrence) {
        return heldAsk(household, occurrence).orElseThrow(PossibleClaimQuestions::notAsked);
    }

    /** The held question about this occurrence, when there is one. */
    private Optional<HeldAsk> heldAsk(Household household, BillOccurrence occurrence) {
        UUID householdId = household.id();
        Debt debt = heldDebt(household, occurrence).orElse(null);
        if (debt == null || verdictOn(householdId, debt, occurrence).answer() != Answer.NONE) {
            // A payment answers the date (a hand payment claims it), or one may be this row's (the
            // claim question asks): by the one rule (ADR-0086, decision 10).
            return Optional.empty();
        }
        Bill bill = bills.findByIdAndHouseholdId(occurrence.billId(), householdId).orElse(null);
        return Optional.of(
                new HeldAsk(
                        occurrence.id(),
                        occurrence.billId(),
                        bill == null ? "" : bill.name(),
                        occurrence.dueDate(),
                        debt.id(),
                        debt.name(),
                        Money.of(occurrence.actualAmount().orElseThrow(), household.baseCurrency()),
                        occurrence.paidDate().orElse(occurrence.dueDate())));
    }

    /** Newest first. Any member. */
    @Transactional(readOnly = true)
    public List<Question> questions(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        List<Question> found = new ArrayList<>();
        // Every date an automatic mark held the pay-down back on, however long ago (the review of
        // 84ae9df9, M3): a question that expired would leave the bank's payment off the debt.
        for (BillOccurrence occurrence : occurrences.findDebtPaymentHeld(household.id(), null)) {
            question(household, occurrence).ifPresent(found::add);
        }
        found.sort(
                java.util.Comparator.comparing(Question::dueDate)
                        .reversed()
                        .thenComparing(Question::occurrenceId));
        return List.copyOf(found);
    }

    /**
     * Yes: the hand payment pays this date.
     *
     * @throws NotFoundException for an occurrence or payment not this household's
     * @throws ConflictException {@code conflict} when it is no longer asked about
     */
    @Transactional
    public void yes(UUID actorId, UUID occurrenceId, UUID paymentId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        BillOccurrence occurrence = requireOccurrence(household.id(), occurrenceId);
        Debt debt =
                debts.linkedTo(household.id(), occurrence.billId())
                        .orElseThrow(() -> new NotFoundException("no such payment"));
        DebtPayment payment =
                payments.findOne(household.id(), debt.id(), paymentId)
                        .orElseThrow(() -> new NotFoundException("no such payment"));
        if (payment.claimedDueDate().filter(occurrence.dueDate()::equals).isPresent()
                || (payment.billOccurrenceId().isPresent()
                        && !occurrence.debtPaymentHeld()
                        && !payments.existsForOccurrence(household.id(), occurrence.id()))) {
            // The same answer again.
            return;
        }
        // The row, then the debt: No's order, the automatic mark's (the review of 84ae9df9, L1).
        // Asked again under both, so a No that logged the bank's payment first is seen, and this
        // Yes is a 409 instead of a claim on top of it.
        occurrence
                .transactionId()
                .ifPresent(
                        row ->
                                TransactionLocks.lockInOrder(
                                        transactions, household.id(), List.of(row)));
        debtPayments.lockInOrder(actorId, List.of(debt.id()));
        occurrence = requireOccurrence(household.id(), occurrenceId);
        Question asked = requireAsked(household, occurrence);
        if (!asked.paymentId().equals(paymentId)) {
            throw new ConflictException(ErrorCode.CONFLICT, "that payment is not the one asked");
        }
        if (payment.billOccurrenceId().isPresent()) {
            // A tick's payment, already on another date of the bill: the bank's row is that same
            // money, so the loan keeps the one payment and the hold is spent.
            occurrence.debtPaymentHeld(false);
            occurrences.saveAndFlush(occurrence);
            return;
        }
        debtPayments.claimBillDate(actorId, asked.debtId(), paymentId, occurrence.dueDate());
    }

    /**
     * No: the bank's row is another payment, logged now as the automatic mark would have.
     *
     * @return the payment logged
     * @throws ConflictException {@code conflict} when it is no longer asked about
     */
    @Transactional
    public UUID no(UUID actorId, UUID occurrenceId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        BillOccurrence occurrence = requireOccurrence(household.id(), occurrenceId);
        UUID row = occurrence.transactionId().orElseThrow(() -> notAsked());
        // The row before the debt, as the automatic mark takes them.
        TransactionLocks.lockInOrder(transactions, household.id(), List.of(row));
        Optional<DebtPayment> already =
                payments.findLoggedForOccurrence(household.id(), occurrence.id()).stream()
                        .filter(found -> row.equals(found.planLinkTransactionId().orElse(null)))
                        .findFirst();
        if (already.isPresent()) {
            return already.get().id();
        }
        Question asked = requireAsked(household, occurrence);
        debtPayments.lockInOrder(actorId, List.of(asked.debtId()));
        asked = requireAsked(household, occurrence);
        LocalDate paid =
                HouseholdDay.of(null, clock.instant(), LocalDate.now(clock))
                        .noLaterThanToday(asked.rowDate());
        DebtPaymentView logged =
                debtPayments.logForPlanLink(
                        actorId,
                        asked.debtId(),
                        new NewDebtPayment(
                                paid,
                                asked.rowAmount().amount().toPlainString(),
                                null,
                                occurrence.id(),
                                null,
                                null),
                        household.baseCurrency(),
                        row);
        if (logged == null) {
            throw new ConflictException(ErrorCode.CONFLICT, "the debt did not take the payment");
        }
        log.info(
                "another payment logged from Needs you householdId={} occurrenceId={} debtId={}"
                        + " byUserId={}",
                household.id(),
                occurrenceId,
                asked.debtId(),
                actorId);
        return logged.id();
    }

    private Question requireAsked(Household household, BillOccurrence occurrence) {
        return question(household, occurrence).orElseThrow(PossibleClaimQuestions::notAsked);
    }

    private static ConflictException notAsked() {
        return new ConflictException(ErrorCode.CONFLICT, "this date is no longer asked about");
    }

    private BillOccurrence requireOccurrence(UUID householdId, UUID occurrenceId) {
        return occurrences
                .findByIdAndHouseholdId(occurrenceId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill date"));
    }

    /**
     * The debt behind a date whose pay-down was held back (V95) and that still has no payment: an
     * automatic mark's, or Needs you's Mark paid's (the review of 993b8a2f, N3), paid with a row,
     * on a debt its bill still pays down by itself.
     */
    private Optional<Debt> heldDebt(Household household, BillOccurrence occurrence) {
        UUID householdId = household.id();
        if (!occurrence.debtPaymentHeld()
                || occurrence.status() != OccurrenceStatus.PAID
                || (occurrence.statusSource() != StatusSource.AUTO_MATCHED
                        && occurrence.statusSource() != StatusSource.MANUAL)
                || occurrence.transactionId().isEmpty()
                || occurrence.actualAmount().filter(amount -> amount.signum() > 0).isEmpty()
                || payments.existsForOccurrence(householdId, occurrence.id())) {
            return Optional.empty();
        }
        return debts.paidByItsBill(householdId, occurrence.billId(), household.baseCurrency());
    }

    /** The one rule on a held date, for the bank row that holds it. */
    private BillClaims.Verdict verdictOn(UUID householdId, Debt debt, BillOccurrence occurrence) {
        return debts.verdict(
                householdId,
                debt,
                occurrence.billId(),
                occurrence.dueDate(),
                occurrence.paidDate().orElse(null),
                occurrence.transactionId().orElse(null),
                occurrence.actualAmount().orElse(null));
    }

    /** The question about this occurrence, when there is one. */
    private Optional<Question> question(Household household, BillOccurrence occurrence) {
        UUID householdId = household.id();
        Debt debt = heldDebt(household, occurrence).orElse(null);
        if (debt == null) {
            return Optional.empty();
        }
        // The payment that may be this one, by the one rule (ADR-0086, decision 10): a hand payment
        // that may claim the date, or what made the link hold the pay-down back. Named, so a Yes
        // never pays the loan twice (round 4 on ba28a2a2, item 4). One that answers the date asks
        // nothing: it pays it.
        BillClaims.Verdict verdict = verdictOn(householdId, debt, occurrence);
        if (verdict.answer() != Answer.ASK) {
            return Optional.empty();
        }
        DebtPayment possible = verdict.payment();
        Bill bill = bills.findByIdAndHouseholdId(occurrence.billId(), householdId).orElse(null);
        BigDecimal charge = occurrence.actualAmount().get();
        LocalDate rowDate = occurrence.paidDate().orElse(occurrence.dueDate());
        return Optional.of(
                new Question(
                        occurrence.id(),
                        occurrence.billId(),
                        bill == null ? "" : bill.name(),
                        occurrence.dueDate(),
                        debt.id(),
                        debt.name(),
                        possible.id(),
                        Money.of(possible.amount(), debt.currency()),
                        possible.paidDate(),
                        Money.of(charge, household.baseCurrency()),
                        rowDate));
    }
}
