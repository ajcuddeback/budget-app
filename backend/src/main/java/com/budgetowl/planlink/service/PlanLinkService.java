package com.budgetowl.planlink.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.service.BeforeTheBill;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.bill.service.StatusRecord;
import com.budgetowl.checkin.service.ChargeRuleService;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.domain.IncomeReceipt;
import com.budgetowl.income.domain.IncomeSource;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.income.persistence.IncomeSourceRepository;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.PaycheckView;
import com.budgetowl.planlink.service.PlanLinkGate.Refusal;
import com.budgetowl.planlink.service.PlanLinkViews.Attached;
import com.budgetowl.planlink.service.PlanLinkViews.Kind;
import com.budgetowl.planlink.service.PlanLinkViews.MarkedPaid;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.OwnedChargeDeletion;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Attaching an existing transaction to the bill occurrence or paycheck it paid, and detaching it
 * again (#112, ADR-0045).
 *
 * <p><b>No new money path.</b> A bill attach is {@link BillService#recordFromCheckIn}, the very
 * call the weekly check-in's step 3 makes; a paycheck attach is the paycheck {@code PUT}'s own
 * {@code transactionId} path. Neither writes a transaction: the account balance does not move, and
 * the occurrence or receipt <em>links</em> (it does not own) the transaction, so detaching or
 * undoing it never deletes the row.
 *
 * <p><b>One owner per transaction.</b> The transaction row is locked first, then everything that
 * can own it is asked at once ({@link PlanLinkGate}); a second attach, or an attach of a row an
 * envelope entry, debt payment, goal contribution, paycheck, bill or asset sale already owns, is
 * {@code 409 transaction-already-planned}. The unique indexes on {@code
 * bill_occurrences.transaction_id} and {@code income_receipts.transaction_id} stay as the backstop.
 *
 * <p>Roles are enforced here: a {@code VIEWER} is a {@code 403} before any look-up, and the
 * household is the caller's verified one, never a request field.
 */
@Service
public class PlanLinkService implements OwnedChargeDeletion {

    private static final Logger log = LoggerFactory.getLogger(PlanLinkService.class);

    private final MembershipService memberships;
    private final TransactionRepository transactions;
    private final PlanLinkGate gate;
    private final BillService bills;
    private final BillRepository billRows;
    private final BillOccurrenceRepository occurrences;
    private final IncomeService income;
    private final IncomeSourceRepository incomeSources;
    private final ChargeRuleService chargeRules;
    private final DebtPaymentService debtPayments;
    private final PlanLinkDebts debts;
    private final Clock clock;

    /** Many collaborators: a bill, a paycheck and a charge rule, each with its own look-ups. */
    private final AccountRepository accounts;

    private final BankRows bankRows;
    private final IncomeReceiptRepository incomeReceipts;
    private final RecordedDeposits recordedDeposits;
    private final EntityManager entityManager;

    public PlanLinkService(
            MembershipService memberships,
            TransactionRepository transactions,
            PlanLinkGate gate,
            BillService bills,
            BillRepository billRows,
            BillOccurrenceRepository occurrences,
            IncomeService income,
            IncomeSourceRepository incomeSources,
            ChargeRuleService chargeRules,
            DebtPaymentService debtPayments,
            PlanLinkDebts debts,
            Clock clock,
            AccountRepository accounts,
            BankRows bankRows,
            IncomeReceiptRepository incomeReceipts,
            RecordedDeposits recordedDeposits,
            EntityManager entityManager) {
        this.entityManager = entityManager;
        this.incomeReceipts = incomeReceipts;
        this.recordedDeposits = recordedDeposits;
        this.accounts = accounts;
        this.bankRows = bankRows;
        this.memberships = memberships;
        this.transactions = transactions;
        this.gate = gate;
        this.bills = bills;
        this.billRows = billRows;
        this.occurrences = occurrences;
        this.income = income;
        this.incomeSources = incomeSources;
        this.chargeRules = chargeRules;
        this.debtPayments = debtPayments;
        this.debts = debts;
        this.clock = clock;
    }

    /**
     * Pays {@code billId}'s occurrence on {@code dueDate} with this charge: {@code PAID}, the
     * actual amount the charge's size, the paid date the charge's date, {@code statusSource
     * MANUAL}.
     *
     * @param recordDebtPayment also record a payment on the debt this bill pays off, exactly as the
     *     check-in's debt prompt does: a payment linked to the occurrence, no transaction written
     *     (the charge is already in the ledger), so no account balance moves; only for a bill that
     *     pays a debt in the plan
     * @param rememberRule also write the charge rule for this payee and account, as the check-in
     *     does; needs a payee on the transaction
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a transaction, bill or date that is not this household's
     * @throws ConflictException {@code transaction-already-planned}; {@code conflict} for an
     *     occurrence that is already paid or skipped; {@code bill-inactive}
     * @throws InvalidRequestException {@code plan-link-not-applicable} for a transfer, another
     *     currency or money in; {@code validation-failed} for {@code rememberRule} with no payee
     */
    @Transactional
    public Attached attachToBill(
            UUID actorId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            boolean recordDebtPayment) {
        return attachToBill(
                actorId, transactionId, billId, dueDate, rememberRule, recordDebtPayment, null);
    }

    /** {@link #attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean, boolean)}, no second. */
    @Transactional
    public Attached attachToBill(
            UUID actorId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            Boolean recordDebtPayment) {
        return attachToBill(
                actorId, transactionId, billId, dueDate, rememberRule, recordDebtPayment, false);
    }

    /**
     * The hand attach as a client asks for it (ADR-0086, decision 10: one real payment pays the
     * loan down at most once, and a payment that really went to the loan always pays it down).
     *
     * <ul>
     *   <li>{@code false}: the person's no; nothing is logged on the loan.
     *   <li>absent ({@code null}): logged when the debt pays down by itself ({@link
     *       PlanLinkDebts#paidAutomatically}), whatever the distance from the row to the date;
     *       never on a fill (the Bills sheet's path, where an older phone's unticked box sent
     *       nothing).
     *   <li>{@code true}: logged.
     * </ul>
     *
     * Absent or {@code true}, by the one rule ({@link PlanLinkDebts#verdict}): a payment that
     * answers the chosen date means nothing more is logged and the answer says {@code
     * debtPaymentSkipped: ALREADY_LOGGED}; one that may be this real payment holds the pay-down
     * back and Needs you asks. Only {@code true} with {@code secondPayment} (the person ticked the
     * box past the "already logged" note) logs one all the same.
     */
    @Transactional
    public Attached attachToBill(
            UUID actorId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            Boolean recordDebtPayment,
            boolean secondPayment) {
        Recording recording;
        if (recordDebtPayment != null) {
            recording = recordDebtPayment ? Recording.ALWAYS : Recording.NEVER;
        } else {
            // A date already paid with no transaction is only filled (ADR-0086), and filling is
            // what the Bills sheet's "Use a transaction" sends here: an older phone that unticked
            // its box there sent nothing, so absent stays never (0.8.2 review, M2).
            UUID householdId = memberships.requireMembership(actorId).household().id();
            boolean fill =
                    occurrences
                            .findOne(householdId, billId, dueDate)
                            .filter(BillOccurrence::isPaidWithoutTransaction)
                            .isPresent();
            recording = fill ? Recording.NEVER : Recording.WHEN_CERTAIN;
        }
        return attachBill(
                actorId,
                transactionId,
                billId,
                dueDate,
                rememberRule,
                recording,
                null,
                secondPayment);
    }

    /**
     * What of the debt payment an attach records counts toward a planned extra (#170): the question
     * "Count the extra $X toward December's planned extra?" answered Yes.
     */
    public record PlannedExtraPart(UUID plannedExtraId, BigDecimal part) {

        public PlannedExtraPart {
            java.util.Objects.requireNonNull(plannedExtraId, "plannedExtraId");
            java.util.Objects.requireNonNull(part, "part");
        }

        /** Carries an amount; never printed. */
        @Override
        public String toString() {
            return "PlannedExtraPart[" + plannedExtraId + "]";
        }
    }

    /**
     * The debt in the plan this bill pays off, if any: unarchived, not paid off, in the base
     * currency. What {@code recordDebtPayment} records against. Read without a lock.
     */
    @Transactional(readOnly = true)
    public Optional<Debt> debtPaidBy(UUID householdId, UUID billId, Currency base) {
        return debts.payingDebtOf(householdId, billId, base);
    }

    /** What a door outside this class does with the loan payment a linked row would log. */
    public enum LinkedPayment {
        /** Log it. */
        PAY,
        /** The loan already has this real payment: log nothing. */
        ALREADY_ON_THE_LOAN,
        /** It may already be on the loan: hold the pay-down back, and Needs you asks. */
        ASK
    }

    /**
     * The one rule (ADR-0086, decision 10), for a door outside this class that logs a bill date's
     * debt payment for a linked row (a check-in's charge) or offers to (the extra question). Read
     * in the caller's transaction.
     */
    @Transactional(readOnly = true)
    public LinkedPayment linkedPayment(
            UUID actorId,
            UUID debtId,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            BigDecimal rowAmount) {
        Household household = memberships.requireMembership(actorId).household();
        Debt debt =
                debts.linkedTo(household.id(), billId)
                        .filter(found -> found.id().equals(debtId))
                        .orElse(null);
        if (debt == null) {
            return LinkedPayment.PAY;
        }
        return switch (debts.verdict(
                        household.id(), debt, billId, dueDate, rowDate, rowId, rowAmount)
                .answer()) {
            case ANSWERED -> LinkedPayment.ALREADY_ON_THE_LOAN;
            case ASK ->
                    asksInNeedsYou(household, billId, debt) ? LinkedPayment.ASK : LinkedPayment.PAY;
            case NONE -> LinkedPayment.PAY;
        };
    }

    /**
     * Whether marking this bill date paid also pays down the debt behind it without asking (#176):
     * {@link PlanLinkDebts#paidAutomatically}, the rule the automatic marks use, so a person's one
     * tap in Needs you records what the matcher would have.
     */
    @Transactional(readOnly = true)
    public boolean paysDebtAutomatically(
            UUID householdId, UUID billId, LocalDate dueDate, Currency base) {
        return debts.paidAutomatically(householdId, billId, dueDate, base).isPresent();
    }

    /**
     * {@link #attachToBill(UUID, UUID, UUID, LocalDate, boolean, boolean)}, with the recorded debt
     * payment counting {@code extra} toward a planned extra (#170). The planned extra is checked
     * where every payment's link is, under the debt's lock and then its own: the same month as the
     * payment, this debt's or sent here by Let the plan decide, and never past what is left.
     *
     * @param extra null for none; needs {@code recordDebtPayment}
     */
    @Transactional
    public Attached attachToBill(
            UUID actorId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            boolean recordDebtPayment,
            PlannedExtraPart extra) {
        return attachBill(
                actorId,
                transactionId,
                billId,
                dueDate,
                rememberRule,
                recordDebtPayment ? Recording.ALWAYS : Recording.NEVER,
                extra,
                false);
    }

    /**
     * Needs you's <i>Mark paid</i> on an in-range row (#176): the attach, paying down the debt
     * behind the bill only when {@link #paysDebtAutomatically} holds, <b>decided under the debt's
     * lock</b> (#176 review, M2), so a payment a person logs on the debt at the same moment is seen
     * and the debt is paid down once.
     */
    @Transactional
    public Attached attachToBillPayingWhenCertain(
            UUID actorId, UUID transactionId, UUID billId, LocalDate dueDate) {
        return attachBill(
                actorId,
                transactionId,
                billId,
                dueDate,
                false,
                Recording.WHEN_CERTAIN,
                null,
                false);
    }

    /** Whether a payment on the bill's debt answers this date (the rule's first answer). */
    private boolean answeredOnTheLoan(Household household, UUID billId, LocalDate dueDate) {
        return debts.linkedTo(household.id(), billId)
                .map(
                        debt ->
                                debts.verdict(
                                                        household.id(),
                                                        debt,
                                                        billId,
                                                        dueDate,
                                                        null,
                                                        null,
                                                        null)
                                                .answer()
                                        == BillClaims.Answer.ANSWERED)
                .orElse(false);
    }

    /**
     * Whether Needs you can ask about this debt's held date (PossibleClaimQuestions): only a debt
     * its bill pays down by itself. Any other is paid on the person's tick, never held silently.
     */
    private boolean asksInNeedsYou(Household household, UUID billId, Debt debt) {
        return debts.paidByItsBill(household.id(), billId, household.baseCurrency())
                .filter(own -> own.id().equals(debt.id()))
                .isPresent();
    }

    /** Whether an attach records a payment on the debt behind the bill. */
    private enum Recording {
        NEVER,
        ALWAYS,
        /** Only when {@link PlanLinkDebts#paidAutomatically} holds under the debt's lock. */
        WHEN_CERTAIN
    }

    private Attached attachBill(
            UUID actorId,
            UUID transactionId,
            UUID billId,
            LocalDate dueDate,
            boolean rememberRule,
            Recording recording,
            PlannedExtraPart extra,
            boolean secondPayment) {
        boolean recordDebtPayment = recording == Recording.ALWAYS;
        if (extra != null && !recordDebtPayment) {
            throw new IllegalArgumentException("a planned extra part needs a debt payment");
        }
        Household household = memberships.requireWriteAccess(actorId).household();
        CalendarRange.within(dueDate, "dueDate");
        Transaction transaction = lockedAttachable(household, transactionId);
        if (transaction.amount().signum() >= 0) {
            throw notApplicable("WRONG_DIRECTION");
        }
        if (rememberRule && transaction.payeeId().isEmpty()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a charge rule needs a payee on the transaction",
                    Map.of("field", "rememberRule"));
        }
        Debt debt = null;
        if (recordDebtPayment) {
            debt =
                    debts.payingDebtOf(household.id(), billId, household.baseCurrency())
                            .orElseThrow(
                                    () ->
                                            new InvalidRequestException(
                                                    ErrorCode.VALIDATION_FAILED,
                                                    "only a debt's bill records a payment",
                                                    Map.of("field", "recordDebtPayment")));
            if (debts.heldAtACard(household.id(), debt)) {
                // The row left an account, but the card it paid did not move (#176, G3): Pay a
                // card is what pays this debt, and marks this bill.
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "this debt is paid by paying the card",
                        Map.of("field", "recordDebtPayment", "reason", "pay-the-card"));
            }
        }
        // Needs you's Mark paid: the debt a payment of this bill pays down by itself, decided under
        // its lock (#176 review, M2).
        if (recording == Recording.WHEN_CERTAIN) {
            Debt payable =
                    debts.paidByItsBill(household.id(), billId, household.baseCurrency())
                            .orElse(null);
            if (payable != null) {
                // The row (held above), then the debt, then the bill.
                debtPayments.lockInOrder(actorId, List.of(payable.id()));
                UUID locked = payable.id();
                payable =
                        debts.paidByItsBill(household.id(), billId, household.baseCurrency())
                                .filter(again -> again.id().equals(locked))
                                .orElse(null);
            }
            debt = payable;
        } else if (debt != null) {
            debtPayments.lockInOrder(actorId, List.of(debt.id()));
        }
        // One real payment pays the loan down at most once, and ambiguity is never silent
        // (ADR-0086, decision 10): a payment that answers the chosen date means the bill is linked
        // and nothing more is logged; one that may be this row's holds the pay-down back and Needs
        // you asks. Unless the person says it is a second payment. Decided under the debt's lock.
        // On Mark paid, a typed payment that answers the date holds it too, exactly as an
        // automatic mark does (V95), so deleting that payment records the bank's (the review of
        // 993b8a2f, N3: an escrow change takes a mortgage out of range, and this is its path).
        String skipped = null;
        Debt heldFor = null;
        if (debt != null && !(recordDebtPayment && secondPayment)) {
            BillClaims.Verdict verdict =
                    debts.verdict(
                            household.id(),
                            debt,
                            billId,
                            dueDate,
                            transaction.date(),
                            transaction.id(),
                            transaction.amount());
            if (verdict.answer() == BillClaims.Answer.ANSWERED) {
                if (recording == Recording.WHEN_CERTAIN) {
                    heldFor = debt;
                }
                debt = null;
                skipped = Attached.ALREADY_LOGGED;
            } else if (verdict.answer() == BillClaims.Answer.ASK
                    && asksInNeedsYou(household, billId, debt)) {
                heldFor = debt;
                debt = null;
                skipped = Attached.ASKED;
            }
        }
        Money charge = Money.of(transaction.amount().negate(), household.baseCurrency());
        if (debt != null) {
            // Accounts, then debts, then planned extras, then bills (debt-plan.md): the debt is
            // held before the bill is, and so is the planned extra the payment counts toward
            // (#172), as Pay a card takes them. The transaction's own row lock, taken above, is
            // first everywhere it is taken.
            debtPayments.lockInOrder(actorId, List.of(debt.id()));
            if (extra != null) {
                debtPayments.lockPlannedExtraBeforeBills(actorId, extra.plannedExtraId());
            }
        }

        BillService.LinkedOccurrence linked =
                bills.attachTransaction(
                        actorId,
                        billId,
                        dueDate,
                        charge,
                        transaction.date(),
                        transaction.id(),
                        StatusSource.MANUAL);
        UUID occurrenceId = linked.occurrenceId();
        boolean debtPaymentRecorded = false;
        // A payment already answering the occurrence (a "Mark paid" tick logged it, or one an older
        // un-pay left behind) stands: a second would count the loan down twice. A bill paid with no
        // transaction and no payment, as after its recorded one was deleted, gets one here (#113).
        if (debt != null && !debtPayments.hasPaymentForOccurrence(actorId, occurrenceId)) {
            // The payment the check-in's prompt logs, dated the charge's own day and never later
            // than today, and marked as this attach's own so that detaching removes only it.
            LocalDate paid =
                    HouseholdDay.of(null, clock.instant(), LocalDate.now(clock))
                            .noLaterThanToday(transaction.date());
            debtPaymentRecorded =
                    debtPayments.logForPlanLink(
                                    actorId,
                                    debt.id(),
                                    new NewDebtPayment(
                                            paid,
                                            charge.amount().toPlainString(),
                                            null,
                                            occurrenceId,
                                            null,
                                            null,
                                            extra == null ? null : extra.plannedExtraId(),
                                            extra == null ? null : extra.part().toPlainString()),
                                    household.baseCurrency(),
                                    transaction.id())
                            != null;
        }
        if (heldFor != null && !debtPayments.hasPaymentForOccurrence(actorId, occurrenceId)) {
            bills.holdDebtPayment(actorId, occurrenceId);
            log.info(
                    "debt payment held for a payment logged by hand on Mark paid householdId={}"
                            + " billId={} debtId={}",
                    household.id(),
                    billId,
                    heldFor.id());
        }
        if (rememberRule) {
            chargeRules.remember(
                    actorId, transaction.payeeId().orElseThrow(), transaction.accountId(), billId);
        }

        BillOccurrence occurrence =
                occurrences
                        .findByIdAndHouseholdId(occurrenceId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such occurrence"));
        Bill bill =
                billRows.findByIdAndHouseholdId(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        log.info(
                "transaction attached to a bill householdId={} transactionId={} billId={}"
                        + " dueDate={} ruleRemembered={} byUserId={}",
                household.id(),
                transaction.id(),
                billId,
                occurrence.dueDate(),
                rememberRule,
                actorId);
        return new Attached(
                transaction.id(),
                Kind.BILL,
                billId,
                bill.name(),
                occurrence.dueDate(),
                null,
                null,
                null,
                charge,
                occurrence.statusSource(),
                rememberRule,
                debtPaymentRecorded,
                skipped);
    }

    /**
     * Marks this source's paycheck on {@code payDate} received, with this deposit.
     *
     * @throws NotFoundException for a transaction, source or date that is not this household's
     * @throws ConflictException {@code transaction-already-planned}; {@code conflict} for a
     *     paycheck already received
     * @throws InvalidRequestException {@code plan-link-not-applicable} for a transfer, another
     *     currency or money out
     */
    @Transactional
    public Attached attachToIncome(
            UUID actorId, UUID transactionId, UUID incomeSourceId, LocalDate payDate) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Transaction transaction = lockedAttachable(household, transactionId);
        if (transaction.amount().signum() <= 0) {
            throw notApplicable("WRONG_DIRECTION");
        }
        PaycheckView received =
                income.attachDeposit(actorId, incomeSourceId, payDate, transaction.id());
        IncomeSource source =
                incomeSources
                        .findByIdAndHouseholdId(incomeSourceId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such income source"));
        log.info(
                "transaction attached to a paycheck householdId={} transactionId={}"
                        + " incomeSourceId={} payDate={} byUserId={}",
                household.id(),
                transaction.id(),
                incomeSourceId,
                payDate,
                actorId);
        return new Attached(
                transaction.id(),
                Kind.INCOME,
                null,
                null,
                null,
                incomeSourceId,
                source.name(),
                payDate,
                received.receivedAmount(),
                null,
                false,
                false,
                null);
    }

    /**
     * "Use this bank deposit instead" (0.10.2): this deposit, which nothing owns, becomes the
     * paycheck's in place of the deposit its receipt recorded when it was marked received by hand.
     * That recorded deposit is deleted, and only it (ADR-0045), in the same save, so the account
     * counts the money once: the bank's row already moved it.
     *
     * <p><b>Lock order</b>, as a paycheck {@code PUT} takes them: both rows in id order, then the
     * source ({@link IncomeService#replaceRecordedDeposit}).
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a transaction, source or date that is not this household's, or
     *     a paycheck with nothing received
     * @throws ConflictException {@code transaction-already-planned}; {@code conflict} for a
     *     paycheck with no deposit of its own to replace; {@code deposit-not-replaceable} with
     *     {@code params.reason} for one the bank settled, a person edited, or a transfer took
     * @throws InvalidRequestException {@code plan-link-not-applicable} for a transfer, another
     *     currency or money out
     */
    @Transactional
    public Attached replaceRecordedDeposit(
            UUID actorId, UUID transactionId, UUID incomeSourceId, LocalDate payDate) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        // Another household's source is a 404 before anything is read about its paychecks.
        IncomeSource source =
                incomeSources
                        .findByIdAndHouseholdId(incomeSourceId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such income source"));
        // Nothing is read of either row before its lock (security review of 408b0b1a, M1): a row
        // read first would be the one the lock hands back, as it was then.
        UUID recordedId =
                incomeReceipts
                        .findOne(householdId, incomeSourceId, payDate)
                        .filter(IncomeReceipt::recordedTransaction)
                        .flatMap(IncomeReceipt::transactionId)
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.CONFLICT,
                                                "this paycheck has no deposit of its own to"
                                                        + " replace"));
        // Both rows, in id order, before the source: the paycheck PUT's order.
        java.util.SortedSet<UUID> rows =
                new java.util.TreeSet<>(List.of(transactionId, recordedId));
        Map<UUID, Transaction> locked = new HashMap<>();
        for (UUID row : rows) {
            transactions
                    .findByIdAndHouseholdIdForUpdate(row, householdId)
                    .ifPresent(
                            found -> {
                                // The row as it stands under the lock, whatever the persistence
                                // context held: a pairing that committed a moment ago is seen.
                                entityManager.refresh(found);
                                locked.put(found.id(), found);
                            });
        }
        if (transactionId.equals(recordedId)) {
            // The paycheck's own deposit is not a bank row to put in its place.
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "something in the plan already owns this transaction");
        }
        Transaction bankRow = lockedAttachable(household, transactionId);
        if (bankRow.amount().signum() <= 0) {
            throw notApplicable("WRONG_DIRECTION");
        }
        Transaction recorded = locked.get(recordedId);
        if (recorded == null) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this paycheck's deposit changed a moment ago");
        }
        RecordedDeposits.requireReplaceable(
                recordedDeposits.refusal(
                        householdId,
                        recorded,
                        payDate,
                        source.name(),
                        source.accountId().orElse(null)),
                payDate,
                bankRow.date());
        PaycheckView received =
                income.replaceRecordedDeposit(
                        actorId, incomeSourceId, payDate, recordedId, bankRow);
        log.info(
                "transaction replaced a paycheck's recorded deposit householdId={}"
                        + " transactionId={} incomeSourceId={} payDate={} byUserId={}",
                householdId,
                transactionId,
                incomeSourceId,
                payDate,
                actorId);
        return new Attached(
                transactionId,
                Kind.INCOME,
                null,
                null,
                null,
                incomeSourceId,
                source.name(),
                payDate,
                received.receivedAmount(),
                null,
                false,
                false,
                null);
    }

    /**
     * Attaches to whichever the target names; the one dispatch the hand attach, the save-time
     * attach and the occurrence {@code PUT} share, so their rules cannot drift.
     */
    @Transactional
    public Attached attach(UUID actorId, UUID transactionId, PlanLinkTarget target) {
        return target.isBill()
                ? attachToBill(
                        actorId,
                        transactionId,
                        target.billId(),
                        target.dueDate(),
                        target.rememberRule(),
                        target.recordDebtPayment(),
                        target.secondDebtPayment())
                : attachToIncome(actorId, transactionId, target.incomeSourceId(), target.payDate());
    }

    /**
     * The occurrence {@code PUT}'s "Use a transaction already recorded" (#115): marks the
     * occurrence paid with this transaction, under every rule of the hand attach (household's own,
     * money out, base currency, not a transfer, nothing owns it, the occurrence unpaid or paid with
     * no transaction), and answers as the {@code PUT} does.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a transaction, bill or date that is not this household's (an
     *     occurrence that already holds exactly this transaction is answered as it stands)
     */
    @Transactional
    public OccurrenceView markBillPaidWithTransaction(
            UUID actorId, UUID billId, LocalDate dueDate, UUID transactionId) {
        return markBillPaidWithTransaction(actorId, billId, dueDate, transactionId, false);
    }

    /**
     * {@link #markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID)} that can also record the
     * payment on the debt the bill pays off (#127), exactly as the hand attach's {@code
     * recordDebtPayment} does. Putting the transaction the occurrence already holds changes
     * nothing, and so records nothing.
     */
    @Transactional
    public OccurrenceView markBillPaidWithTransaction(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            UUID transactionId,
            boolean recordDebtPayment) {
        return markBillPaidWithTransaction(
                        actorId, billId, dueDate, transactionId, recordDebtPayment, false)
                .occurrence();
    }

    /**
     * {@link #markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID, boolean)} as the occurrence
     * {@code PUT} asks for it (0.8.2): {@code secondPayment} is the plan-link attach's {@code
     * secondDebtPayment}, and the answer says what was done on the loan, never what was asked.
     */
    @Transactional
    public MarkedPaid markBillPaidWithTransaction(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            UUID transactionId,
            boolean recordDebtPayment,
            boolean secondPayment) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        boolean alreadyThis =
                occurrences
                        .findOne(householdId, billId, dueDate)
                        .flatMap(row -> row.transactionId())
                        .filter(transactionId::equals)
                        .isPresent();
        String skipped = null;
        if (!alreadyThis) {
            skipped =
                    attachToBill(
                                    actorId,
                                    transactionId,
                                    billId,
                                    dueDate,
                                    false,
                                    recordDebtPayment,
                                    secondPayment)
                            .debtPaymentSkipped();
        }
        // Idempotent, as the PUT is: the occurrence already holds exactly this transaction.
        return marked(householdId, actorId, billId, dueDate, skipped);
    }

    /** The occurrence as it stands, and whether a payment on the loan now answers it. */
    private MarkedPaid marked(
            UUID householdId, UUID actorId, UUID billId, LocalDate dueDate, String skipped) {
        OccurrenceView view = bills.recordedOccurrence(actorId, billId, dueDate);
        boolean recorded =
                occurrences
                        .findOne(householdId, billId, dueDate)
                        .map(row -> debtPayments.answersOccurrence(householdId, row.id()))
                        .orElse(false);
        return new MarkedPaid(view, recorded, recorded ? null : skipped);
    }

    /**
     * Whether a payment on the bill's loan answers this date (0.8.2): what the occurrence {@code
     * PUT} tells the client, so a screen says what the server did. Any member may read.
     */
    @Transactional(readOnly = true)
    public boolean debtPaymentAnswers(UUID actorId, UUID billId, LocalDate dueDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return occurrences
                .findOne(householdId, billId, dueDate)
                .map(row -> debtPayments.answersOccurrence(householdId, row.id()))
                .orElse(false);
    }

    /**
     * The occurrence {@code PUT} using the bank's row (rule 30): claims the row the token names in
     * the account and for the amount the person is paying, then links it exactly as "Use a
     * transaction already recorded" does, so the occurrence takes its date and amount, records
     * nothing, and un-paying only detaches.
     *
     * @param paidDate the date the person is paying on, or null for today
     * @throws ConflictException {@code bank-match-stale}
     */
    @Transactional
    public MarkedPaid markBillPaidFromBankRow(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            String bankMatchToken,
            UUID accountId,
            String actualAmount,
            LocalDate paidDate,
            LocalDate today,
            boolean recordDebtPayment,
            boolean secondPayment) {
        Household household = memberships.requireWriteAccess(actorId).household();
        // Another household's bill is a 404 before anything is claimed.
        billRows.findByIdAndHouseholdId(billId, household.id())
                .orElseThrow(() -> new NotFoundException("no such bill"));
        // Accounts, then transactions (the lock order in bills-and-income.md).
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(accountId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such account"));
        Money paid =
                AmountText.parse(
                        actualAmount, account.currency(), AmountText.Sign.POSITIVE, "actualAmount");
        LocalDate date =
                paidDate != null
                        ? paidDate
                        : HouseholdDay.of(today, clock.instant(), LocalDate.now(clock))
                                .markedPaidOn();
        // A repeat of a request that already succeeded is answered, not refused as stale.
        Transaction named = bankRows.lockNamed(household.id(), List.of(bankMatchToken)).getFirst();
        if (named.accountId().equals(account.id())
                && named.amount().compareTo(paid.amount().negate()) == 0
                && occurrences
                        .findOne(household.id(), billId, dueDate)
                        .filter(held -> !held.recordedTransaction())
                        .filter(held -> held.transactionId().filter(named.id()::equals).isPresent())
                        // Asking for a debt payment, or not, is part of what was asked; a repeat
                        // of a yes the rule answered (already on the loan, or held for Needs
                        // you) is the same answer (round 4 on ba28a2a2, item 5).
                        .filter(
                                held ->
                                        debtPayments.answersOccurrence(household.id(), held.id())
                                                        == recordDebtPayment
                                                || (recordDebtPayment
                                                        && (held.debtPaymentHeld()
                                                                || answeredOnTheLoan(
                                                                        household, billId,
                                                                        dueDate))))
                        .isPresent()) {
            return marked(household.id(), actorId, billId, dueDate, null);
        }
        Transaction row =
                bankRows.claimOne(
                        household.id(), bankMatchToken, account.id(), paid.amount().negate(), date);
        return markBillPaidWithTransaction(
                actorId, billId, dueDate, row.id(), recordDebtPayment, secondPayment);
    }

    /**
     * The occurrence {@code PUT} when the debt it may pay is in play (#127): the same {@link
     * BillService#record}, with the debt side added in the lock order (accounts, transaction,
     * debts, bills) through {@link BeforeTheBill}.
     *
     * <ul>
     *   <li><b>Paid, with {@code recordDebtPayment}</b>: the payment is logged on the debt the bill
     *       pays off, the very {@link DebtPaymentService#logForPlanLink} an attach calls, linked to
     *       the occurrence and naming the transaction the mark recorded. It records no transaction
     *       of its own, so the account is debited once. The debt comes from the bill on the server,
     *       never the request. A payment already answering the occurrence (a repeat, or a
     *       check-in's) stands and no second is written.
     *   <li><b>Un-paying or skipping</b> (and {@link #forgetOccurrence} and {@link #detach}): every
     *       payment the occurrence logged goes, whichever of a mark, an attach or a check-in wrote
     *       it (#113, ADR-0045). A payment added on the debt itself answers no occurrence and
     *       stays.
     *   <li><b>Re-stating a paid occurrence</b> rebuilds that payment, so a changed amount, date or
     *       account is followed rather than left stale.
     * </ul>
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code recordDebtPayment}
     *     for a status that is not {@code PAID}, a bill that pays no debt in the plan, or a mark
     *     with no account and no transaction of its own to name
     */
    @Transactional
    public OccurrenceView recordOccurrence(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            StatusRecord statement,
            boolean recordDebtPayment) {
        Household household = memberships.requireWriteAccess(actorId).household();
        boolean paid = statement.status() == OccurrenceStatus.PAID;
        if (recordDebtPayment && !paid) {
            throw refusedDebtPayment("only a payment records a debt payment", "not-a-payment");
        }
        DebtSide side = new DebtSide();
        OccurrenceView view =
                bills.record(
                        actorId,
                        billId,
                        dueDate,
                        statement,
                        held -> {
                            if (held != null && !paid) {
                                debtPayments.deleteLoggedForOccurrence(
                                        actorId,
                                        held.occurrenceId(),
                                        debts.linkedDebtIds(household.id(), billId));
                                return;
                            }
                            side.debt =
                                    debts.payingDebtOf(
                                                    household.id(),
                                                    billId,
                                                    household.baseCurrency())
                                            .orElse(null);
                            if (held != null) {
                                // Every debt this write can touch, at once, in the global order.
                                debtPayments.lockForOccurrence(
                                        actorId,
                                        held.occurrenceId(),
                                        debts.linkedDebtIds(household.id(), billId));
                            }
                            if (held != null && held.ownsTransaction()) {
                                // One written before the mark named it (#113) follows it too.
                                debtPayments.nameLoggedForOccurrence(
                                        actorId, held.occurrenceId(), held.transactionId());
                                // The old payment's debt and the bill's current one (they differ
                                // when the bill's debt changed) go in one global order, before
                                // either is written.
                                side.removed =
                                        debtPayments.deleteLoggedByLinking(
                                                actorId,
                                                held.occurrenceId(),
                                                held.transactionId(),
                                                side.debt == null
                                                        ? List.of()
                                                        : List.of(side.debt.id()));
                                if (side.removed > 0 && side.debt == null) {
                                    // It may have been the payment that paid the debt off.
                                    side.debt =
                                            debts.payingDebtOf(
                                                            household.id(),
                                                            billId,
                                                            household.baseCurrency())
                                                    .orElse(null);
                                }
                            }
                            if (!paid || !(recordDebtPayment || side.removed > 0)) {
                                // Nothing to write on the debt after this one.
                                side.debt = null;
                                return;
                            }
                            if (recordDebtPayment) {
                                if (side.debt == null) {
                                    throw refusedDebtPayment(
                                            "only a debt's bill records a payment", "no-debt");
                                }
                                if (statement.paidFromAccountId() == null
                                        && (held == null || !held.ownsTransaction())) {
                                    // Nothing this mark owns to name: undoing it could not tell
                                    // the payment from one logged another way (ADR-0045).
                                    throw refusedDebtPayment(
                                            "pay from an account to record a debt payment",
                                            "needs-account");
                                }
                            }
                            if (side.debt != null) {
                                debtPayments.lockInOrder(actorId, List.of(side.debt.id()));
                            }
                        });
        if (paid && view.recordedTransaction() && view.transactionId() != null) {
            // A payment already answering the occurrence, left by an earlier mark or un-pay, is now
            // about this transaction (#113).
            debtPayments.nameLoggedForOccurrence(
                    actorId,
                    bills.recordedOccurrenceId(actorId, billId, dueDate),
                    view.transactionId());
        }
        if (paid
                && side.debt != null
                && view.recordedTransaction()
                && view.transactionId() != null) {
            UUID occurrenceId = bills.recordedOccurrenceId(actorId, billId, dueDate);
            if (!debtPayments.hasPaymentForOccurrence(actorId, occurrenceId)) {
                LocalDate paidOn =
                        HouseholdDay.of(null, clock.instant(), LocalDate.now(clock))
                                .noLaterThanToday(view.paidDate());
                debtPayments.logForPlanLink(
                        actorId,
                        side.debt.id(),
                        new NewDebtPayment(
                                paidOn,
                                view.actualAmount().amount().toPlainString(),
                                null,
                                occurrenceId,
                                null,
                                null),
                        household.baseCurrency(),
                        view.transactionId());
            }
        }
        return view;
    }

    /**
     * {@code DELETE} of an occurrence: forgets it, and the debt payment it logged with it (#113),
     * as {@link #recordOccurrence} does for un-paying.
     */
    @Transactional
    public void forgetOccurrence(UUID actorId, UUID billId, LocalDate dueDate) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        bills.forget(
                actorId,
                billId,
                dueDate,
                held -> {
                    if (held != null) {
                        debtPayments.deleteLoggedForOccurrence(
                                actorId,
                                held.occurrenceId(),
                                debts.linkedDebtIds(householdId, billId));
                    }
                });
    }

    /**
     * A ledger delete of a charge a bill's mark recorded: the debt payment the occurrence logged
     * goes first (ADR-0045, #127, #113), so the debt is not left credited for money that is gone.
     * Found by the occurrence, so one written before check-ins named the charge goes too.
     */
    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void beforeDelete(UUID actorId, UUID occurrenceId, UUID transactionId) {
        debtPayments.deleteLoggedForOccurrence(actorId, occurrenceId, List.of());
    }

    /** What the hook decided, for the step after the occurrence is written. */
    private static final class DebtSide {
        private int removed;
        private Debt debt;
    }

    private static InvalidRequestException refusedDebtPayment(String message, String reason) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                message,
                Map.of("field", "recordDebtPayment", "reason", reason));
    }

    /**
     * Whether this transaction could be linked to a bill occurrence right now, for a draft that
     * will link it later (a check-in's MARK_PAID answer, #115): the household's own (else {@code
     * 404}), money out, not a transfer, in the household's currency, and owned by nothing. Reads
     * only; the link itself re-checks all of it under locks.
     *
     * @throws NotFoundException for a transaction that is not the household's
     * @throws ConflictException {@code transaction-already-planned}
     * @throws InvalidRequestException {@code plan-link-not-applicable}
     */
    @Transactional(readOnly = true)
    public void requireLinkableOutflow(Household household, UUID transactionId) {
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdId(transactionId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        Refusal refusal = gate.refusal(household, transaction).orElse(null);
        if (refusal == Refusal.ALREADY_PLANNED) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "something in the plan already owns this transaction");
        }
        if (refusal != null) {
            throw notApplicable(refusal.name());
        }
        if (transaction.amount().signum() >= 0) {
            throw notApplicable("WRONG_DIRECTION");
        }
    }

    /**
     * Takes the transaction off the bill occurrence or paycheck it settles. The occurrence returns
     * to {@code DUE} (its amount and date cleared) or the paycheck to expected; the transaction
     * stays exactly as it was, and counts as unplanned again until something owns it.
     *
     * @throws NotFoundException for a transaction that is not this household's, or one nothing here
     *     is attached to
     * @throws ConflictException {@code transaction-recorded-by-bill} or {@code
     *     transaction-recorded-by-income} when the plan item <em>recorded</em> the transaction
     *     ("Paid from", "Record the deposit"): undoing that item deletes it, so it is not a detach
     */
    @Transactional
    public void detach(UUID actorId, UUID transactionId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdIdForUpdate(transactionId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        // The occurrence goes back to due, so what it logged goes first: debts are locked before
        // bills. A recorded transaction is refused below, which rolls this back.
        occurrences
                .findIdByTransaction(household.id(), transaction.id())
                .ifPresent(id -> debtPayments.deleteLoggedForOccurrence(actorId, id, List.of()));
        if (bills.releaseTransaction(actorId, transaction.id()).isPresent()
                || income.releaseDeposit(actorId, transaction.id()).isPresent()) {
            log.info(
                    "transaction detached from the plan householdId={} transactionId={}"
                            + " byUserId={}",
                    household.id(),
                    transaction.id(),
                    actorId);
            return;
        }
        throw new NotFoundException("no bill or paycheck is attached to this transaction");
    }

    /**
     * The transaction, locked, and attachable: this household's, not a transfer, base currency,
     * unowned.
     */
    private Transaction lockedAttachable(Household household, UUID transactionId) {
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdIdForUpdate(transactionId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        Refusal refusal = gate.refusal(household, transaction).orElse(null);
        if (refusal == Refusal.ALREADY_PLANNED) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "something in the plan already owns this transaction");
        }
        if (refusal != null) {
            throw notApplicable(refusal.name());
        }
        return transaction;
    }

    private static InvalidRequestException notApplicable(String reason) {
        return new InvalidRequestException(
                ErrorCode.PLAN_LINK_NOT_APPLICABLE,
                "this transaction cannot be attached to that",
                Map.of("reason", reason));
    }
}
