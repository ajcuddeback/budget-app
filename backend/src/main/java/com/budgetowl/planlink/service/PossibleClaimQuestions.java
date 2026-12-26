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
 * <p><b>Locks:</b> No and Yes both take the row, then the debt (the automatic mark's order), and
 * ask again under them before writing (L1). Every id is resolved through the caller's household.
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
        if (payment.claimedDueDate().filter(occurrence.dueDate()::equals).isPresent()) {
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

    /** The question about this occurrence, when there is one. */
    private Optional<Question> question(Household household, BillOccurrence occurrence) {
        UUID householdId = household.id();
        if (!occurrence.debtPaymentHeld()
                || occurrence.status() != OccurrenceStatus.PAID
                || occurrence.statusSource() != StatusSource.AUTO_MATCHED
                || occurrence.transactionId().isEmpty()
                || occurrence.actualAmount().isEmpty()
                || payments.existsForOccurrence(householdId, occurrence.id())) {
            return Optional.empty();
        }
        Debt debt =
                debts.paidByItsBill(householdId, occurrence.billId(), household.baseCurrency())
                        .orElse(null);
        if (debt == null
                || claims.handPaymentFor(householdId, debt, occurrence.dueDate()).isPresent()) {
            return Optional.empty();
        }
        DebtPayment possible =
                claims.possibleHandPaymentFor(householdId, debt, occurrence.dueDate()).orElse(null);
        if (possible == null) {
            return Optional.empty();
        }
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
