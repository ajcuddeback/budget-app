package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.persistence.HeldBillDate;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.domain.PaymentProvenance;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.persistence.MonthInterestRow;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.PlannedSpending;
import com.budgetowl.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The payments recorded against a debt — the audit trail its balance is derived from.
 *
 * <p><b>A payment is a plan record that can record its own transaction</b> (ADR-0035, amended by
 * ADR-0045). Logging one writes no ledger row and moves no account balance <em>unless the person
 * names the account it was paid from and asks for it to be recorded</em> ({@code
 * recordTransaction}, #88): then the same save writes the money-out transaction in that account,
 * flagged as the payment's own, exactly as a bill's "Paid from" does. Without it — an older client,
 * or a person who imports statements — the payment carries only a nullable {@code transactionId}
 * naming the real movement when the household knows it, and that link is evidence rather than
 * authority. A transaction the payment recorded is deleted with it; one it was merely linked to
 * never is.
 *
 * <p>Five rules are specific to this service:
 *
 * <ul>
 *   <li><b>Interest is charged once per debt per calendar month</b> (ADR-0043). The first payment
 *       recorded for a debt in a month, by its date, carries {@code round(balance × apr ÷ 100 ÷ 12,
 *       minor unit, HALF_EVEN)}; every further payment dated in that month is all principal. One
 *       rule for every writer — a hand-logged payment, a check-in's bill prompt and its surplus —
 *       because all of them build the row through {@link #draft}, and {@link MonthInterest} is the
 *       only place the decision is taken.
 *   <li><b>Writes to one debt are serialised</b> by a row lock on the debt ({@code DebtLocks}), so
 *       two payments recorded at once cannot both find the month unbooked, nor both take their
 *       split against the same balance.
 *   <li><b>The split is computed once and stored.</b> The principal takes the remainder of the
 *       interest, so {@code interest + principal = amount} exactly and no payment loses or invents
 *       a cent — and a payment in cents splits into two cent figures that each display exactly.
 *   <li><b>A correction keeps the interest.</b> Recomputing it against today's rate would rewrite
 *       history to agree with the present.
 *   <li><b>Overpaying is not clamped.</b> A payment whose principal exceeds the balance takes it
 *       below zero and the screen says the debt is overpaid by that much. Clamping would hide a
 *       real error in somebody's favour.
 *   <li><b>A transaction settles at most one debt payment, ever</b> — {@code
 *       ux_debt_payments_transaction_id}, and ADR-0031's argument about one transaction and one
 *       envelope entry. Counting one charge against two debts would understate both balances
 *       plausibly.
 * </ul>
 *
 * <p>Scoped and role-checked as everywhere: another household's debt or payment is a {@code 404},
 * and a {@code VIEWER} reads the whole history and records nothing.
 */
@Service
public class DebtPaymentService {

    private static final Logger log = LoggerFactory.getLogger(DebtPaymentService.class);

    private final MembershipService memberships;
    private final DebtRepository debts;
    private final DebtPaymentRepository payments;
    private final DebtBalanceService balances;
    private final DebtLinks links;
    private final DebtLocks locks;
    private final BillService bills;
    private final TransactionService transactions;
    private final PayeeService payees;

    private final BankRows bankRows;

    private final CardPaymentExtraRepository cardPayments;
    private final BillClaims claims;

    public DebtPaymentService(
            MembershipService memberships,
            DebtRepository debts,
            DebtPaymentRepository payments,
            DebtBalanceService balances,
            DebtLinks links,
            DebtLocks locks,
            TransactionService transactions,
            PayeeService payees,
            BankRows bankRows,
            BillService bills,
            CardPaymentExtraRepository cardPayments,
            BillClaims claims) {
        this.cardPayments = cardPayments;
        this.claims = claims;
        this.bankRows = bankRows;
        this.memberships = memberships;
        this.debts = debts;
        this.payments = payments;
        this.balances = balances;
        this.links = links;
        this.locks = locks;
        this.transactions = transactions;
        this.payees = payees;
        this.bills = bills;
    }

    /**
     * One debt's history, newest first, <b>one page at a time</b>.
     *
     * <p>The page envelope every collection returns (docs/guides/api-style.md), and here also a
     * threat-model control: a household with years of records has more payments than one response
     * should carry. Default 50, maximum 200, and a request over the maximum is clamped rather than
     * rejected.
     */
    @Transactional(readOnly = true)
    public DebtPaymentView.Page list(UUID actorId, UUID debtId, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        Debt debt = require(debtId, household.id());

        Page<DebtPayment> found =
                payments.findForDebt(household.id(), debt.id(), pageable(page, size));
        List<DebtPaymentView> views = new ArrayList<>(found.getNumberOfElements());
        Map<UUID, String> sources = sourceNames(household.id(), found.getContent());
        for (DebtPayment payment : found.getContent()) {
            views.add(view(payment, debt.currency(), sources));
        }
        return new DebtPaymentView.Page(
                List.copyOf(views),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    /** One payment of this household's debt, as {@link #list} shows it. Any member. */
    @Transactional(readOnly = true)
    public DebtPaymentView get(UUID actorId, UUID debtId, UUID paymentId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = require(debtId, householdId);
        return view(requirePayment(householdId, debt.id(), paymentId), debt.currency());
    }

    /**
     * Logs a payment.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code debt-paid-off}, or {@code conflict} where the transaction
     *     already settles another payment or the debt has the most payments we allow
     * @throws NotFoundException if the debt, the transaction or the occurrence is not this
     *     household's
     */
    @Transactional
    public DebtPaymentView log(UUID actorId, UUID debtId, NewDebtPayment requested) {
        return log(actorId, debtId, requested, null);
    }

    /**
     * Logs a payment whose amount the caller worked out in {@code expected}: refused, before
     * anything is written, unless the debt is in that currency. A check-in's bill prompt carries a
     * base-currency amount, and {@link #log(UUID, UUID, NewDebtPayment)} reads the number in the
     * debt's currency, so without this a non-base debt would be paid the wrong amount without
     * complaint (slice-14 security audit, medium 1).
     *
     * <p>That caller pays a <b>bill</b>, so where {@code requested} names the bill occurrence it
     * records only what went to the loan (ADR-0047): the amount less the debt's escrow, insurance
     * and fees, or, while the split needs confirming, no more than the minimum per payment. When
     * nothing went to the loan nothing is recorded, and this returns null.
     *
     * @throws IllegalArgumentException if the debt is not in {@code expected}
     */
    @Transactional
    public DebtPaymentView log(
            UUID actorId, UUID debtId, NewDebtPayment requested, Currency expected) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        if (requested.bankMatchToken() != null) {
            DebtPaymentView repeat = alreadyLogged(household, debtId, requested);
            if (repeat != null) {
                return repeat;
            }
        }
        if (Boolean.TRUE.equals(requested.recordTransaction())
                && requested.paidFromAccountId() != null) {
            // The documented order: accounts, then debts, then bills. The account is taken before
            // the debt, so a card payment (which holds the card first) and this queue, not
            // deadlock.
            links.lockAccount(requested.paidFromAccountId(), household.id());
        }
        if (requested.transactionId() != null) {
            // The transaction before the debt, as attaching and unlinking take them (lock order).
            links.lockTransaction(requested.transactionId(), household.id());
        }
        Transaction bankRow =
                requested.bankMatchToken() == null ? null : claimBankRow(household, requested);
        Debt debt = lock(debtId, household.id());
        if (expected != null && !expected.equals(debt.currency())) {
            throw new IllegalArgumentException("the amount is not in the debt's currency");
        }
        requireNotSettled(debt);
        boolean record = Boolean.TRUE.equals(requested.recordTransaction());
        if (record) {
            requireRecordable(requested);
        }

        requireRoomForAPayment(payments, household.id(), debt.id());

        Currency currency = debt.currency();
        Money amount =
                AmountText.parse(requested.amount(), currency, AmountText.Sign.POSITIVE, "amount");
        boolean saidExtra = Boolean.TRUE.equals(requested.extraPayment());
        if (saidExtra
                && (requested.billDueDate() != null || requested.billOccurrenceId() != null)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "an extra payment pays no bill date",
                    Map.of("field", "extraPayment", "reason", "extra-pays-no-bill-date"));
        }
        if (expected == null
                && isAHandPayment(requested)
                && !saidExtra
                && !Boolean.TRUE.equals(requested.confirmSecondPayment())) {
            // A payment the person called extra is on top, as a planned extra is: never asked.
            requireNotPaidByItsBill(
                    household.id(), debt, requested.paidDate(), requested.billDueDate());
        }
        // The row the payment names, typed, imported or synced (#170), checked under its lock and
        // the debt's: money out in the debt's currency that nothing else owns, and at least as much
        // as the payment says went to the loan.
        Transaction linkedRow =
                requested.transactionId() == null
                        ? null
                        : links.requireSpendingRow(
                                requested.transactionId(), household.id(), currency);
        if (linkedRow != null) {
            requireCoveredBy(linkedRow, amount);
        }
        // The bank's row says when the money moved, as a linked transaction does for a bill, and so
        // does a row the household recorded.
        LocalDate movedOn =
                bankRow != null
                        ? bankRow.date()
                        : linkedRow != null ? linkedRow.date() : requested.paidDate();
        LocalDate paidDate = requireNotInTheFuture(movedOn, "paidDate");
        if (expected != null && requested.billOccurrenceId() != null) {
            // What the bill carries is the debt's terms in the month the payment is dated in
            // (ADR-0056), and the bill's amount on the day.
            amount = towardTheLoan(debt, paidDate, amount);
            if (!amount.isPositive()) {
                return null;
            }
        }

        DebtPayment payment = draft(debt, paidDate, amount, PaymentProvenance.USER_LOGGED).row();
        payment.annotate(requested.note());
        if (linkedRow != null) {
            payment.settledBy(link(linkedRow.id(), household.id(), payment.id()));
            // The row's version moves: an edit read before the link is refused as stale (#170).
            linkedRow.touch();
        }
        if (bankRow != null) {
            if (!links.requireAccount(bankRow.accountId(), household.id())
                    .currency()
                    .equals(currency)) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "this account is in a different currency",
                        Map.of("field", "paidFromAccountId", "reason", "currency-mismatch"));
            }
            // Linked, not recorded: deleting the payment leaves the bank's row (rule 30).
            payment.settledBy(bankRow.id());
        }
        BillOccurrence answered = null;
        if (requested.billOccurrenceId() != null) {
            answered = links.requireOccurrence(requested.billOccurrenceId(), household.id());
            requireOccurrenceOfItsBill(debt, answered);
            payment.recordedFrom(answered.id());
        }
        if (requested.paidFromAccountId() != null) {
            // Resolved through the household like every other id in the body, so another
            // household's account is a 404 rather than a constraint violation.
            payment.paidFrom(
                    links.requireAccount(requested.paidFromAccountId(), household.id()).id());
        }
        if (requested.plannedExtraId() == null
                && requested.billOccurrenceId() == null
                && !saidExtra
                && debt.billId().isPresent()) {
            decideItsClaim(household.id(), debt, payment, requested);
        }
        if (saidExtra) {
            // "No, it's extra": it claims no bill date and may claim none (V96, BillClaims).
            payment.markExtra();
        }
        if (record) {
            recordSpending(household, debt, payment);
        }
        if (requested.billOccurrenceId() == null
                && requested.plannedExtraId() == null
                && !saidExtra
                && (record || bankRow != null)) {
            // Never a payment toward a planned extra: an extra is on top of the regular payment, so
            // it marks no bill date (G8; the review of 84ae9df9, H2). Decided from the request,
            // because the payment is not counted toward the extra until below.
            answerItsBill(actorId, debt, payment);
        }
        if (requested.plannedExtraPart() != null && requested.plannedExtraId() == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a planned extra part needs the planned extra it counts toward",
                    Map.of("field", "plannedExtraId"));
        }
        if (requested.plannedExtraId() != null) {
            // Under the debt's lock, taken above, and the planned extra's: the sum of the parts
            // linked to one row is checked against its amount while nobody else can link to it.
            DebtPlannedExtra extra =
                    locks.lockPlannedExtra(requested.plannedExtraId(), household.id());
            Money part =
                    requireLinkable(
                            household,
                            debt,
                            extra,
                            Money.of(payment.amount(), currency),
                            payment.paidDate(),
                            requested.plannedExtraPart(),
                            Money.of(
                                    othersLinkedTo(extra.id(), household.id(), new UUID(0L, 0L)),
                                    currency));
            payment.fulfils(extra.id(), part);
        }

        DebtPayment saved = save(payment);
        if (answered != null && answered.debtPaymentHeld()) {
            // A payment now answers the date the pay-down was held back on, however it was logged
            // (the automatic mark, Mark paid, No, Record it, or deleting the hand payment): the
            // hold
            // is spent, so deleting this payment later is its own undo and nothing records the
            // bank's payment again behind the person's back (the review of 993b8a2f, N1). Under the
            // debt's lock; the bill's row after it (debts, then bills).
            answered.debtPaymentHeld(false);
        }
        settleOrReopen(debt);
        log.info(
                "debt payment logged householdId={} debtId={} paymentId={} byUserId={} linked={}"
                        + " recorded={}",
                household.id(),
                debtId,
                saved.id(),
                actorId,
                saved.transactionId().isPresent(),
                saved.recordedTransaction());
        return view(saved, currency);
    }

    /**
     * The occurrence a payment answers is a date of this debt's own bill (the security review of
     * de30c0e5). Another debt's date would spend that debt's hold below and silence its question,
     * while paying this debt down for a bill it does not pay.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code billOccurrenceId}
     */
    private static void requireOccurrenceOfItsBill(Debt debt, BillOccurrence occurrence) {
        if (!debt.billId().map(occurrence.billId()::equals).orElse(false)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "that bill date is not this debt's bill",
                    Map.of("field", "billOccurrenceId", "reason", "not-this-debts-bill"));
        }
    }

    /**
     * A payment typed on the debt's page with nothing behind it but the person's word: no bill
     * date, no planned extra (an extra is meant to be on top), no row of the bank's or the
     * ledger's, which would be evidence the money really moved again.
     */
    private static boolean isAHandPayment(NewDebtPayment requested) {
        return requested.billOccurrenceId() == null
                && requested.plannedExtraId() == null
                && requested.transactionId() == null
                && requested.bankMatchToken() == null;
    }

    /**
     * A payment already saved that is the person's word alone, as {@link
     * #isAHandPayment(NewDebtPayment)} is for one being logged: it answers no bill date, is not
     * called extra, and names no row of the bank's or the ledger's after the correction (a row it
     * recorded itself, <i>Take it out of</i>, is still its own word). The planned extra is decided
     * by the caller.
     */
    private static boolean isAHandPayment(DebtPayment payment, Change<UUID> transactionChange) {
        boolean namesARow =
                switch (transactionChange) {
                    case Change.SetTo<UUID> ignored -> true;
                    case Change.Cleared<UUID> ignored -> false;
                    case Change.Unchanged<UUID> ignored ->
                            payment.transactionId().isPresent() && !payment.recordedTransaction();
                };
        return payment.billOccurrenceId().isEmpty() && !payment.isExtraPayment() && !namesARow;
    }

    /**
     * <b>The bill date a payment logged by hand pays, decided once, as it is written, and
     * stored</b> (V100, ADR-0086 decision 14): the {@code billDueDate} the person chose ("Which
     * bill date is this for?", "Is this the 19 August payment? Yes"), else the one bill date still
     * open in the matcher's window around it ({@link BillClaims#openClaim}). With none open there
     * it claims none; with two and no answer it stays undecided, and a bank row it may be is asked
     * about in Needs you. Nothing reads it again later.
     */
    private void decideItsClaim(
            UUID householdId, Debt debt, DebtPayment payment, NewDebtPayment requested) {
        if (requested.billDueDate() != null) {
            if (!claims.isBillDate(
                    householdId, debt, requested.paidDate(), requested.billDueDate())) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "that is not one of the bill's dates near the payment",
                        Map.of("field", "billDueDate", "reason", "not-a-bill-date"));
            }
            payment.claims(requested.billDueDate());
            return;
        }
        BillClaims.OpenClaim open = claims.openClaim(householdId, debt, payment.paidDate());
        if (open.choices().isEmpty()) {
            payment.claims(open.date().orElse(null));
        }
    }

    /**
     * The bill date a payment being moved by a correction still claims: its stored claim while that
     * is a date a payment on its new date may pay ({@link BillClaims#isBillDate}), else none.
     */
    private LocalDate claimStillPayable(
            UUID householdId, Debt debt, DebtPayment payment, LocalDate moved) {
        return payment.claimedDueDate()
                .filter(claim -> claims.isBillDate(householdId, debt, moved, claim))
                .orElse(null);
    }

    /**
     * A correction that moves a payment logged by hand to a date its stored claim cannot be paid
     * from is a new write of the date the claim was decided from (V100, decision 14): the claim is
     * decided again, once, from the new date, as logging it there would. A claim still payable from
     * the new date stands, as the person's or the first decision; nothing else ever moves it.
     */
    private void decideAgainOnItsNewDate(
            UUID householdId, Debt debt, DebtPayment payment, LocalDate moved) {
        if (payment.billOccurrenceId().isPresent()
                || payment.plannedExtraId().isPresent()
                || payment.isExtraPayment()
                || debt.billId().isEmpty()
                || !payment.claimDecided()
                || claimStillPayable(householdId, debt, payment, moved) != null) {
            return;
        }
        BillClaims.OpenClaim open = claims.openClaim(householdId, debt, moved);
        if (open.choices().isEmpty()) {
            payment.claims(open.date().orElse(null));
        } else {
            payment.unclaim();
        }
    }

    /**
     * Refuses a payment logged by hand, or one moved by a correction, onto a bill date the debt's
     * bill already paid it down for (#176 review, M1; the security review of de30c0e5 for the
     * correction). The caller skips it once the person confirmed it is another payment. Since #176
     * a synced "MORTGAGE PMT" pays the mortgage down by itself; a household used to logging it on
     * the debt page as well would otherwise pay it down twice, and with <i>Take it out of</i> debit
     * the account twice. Checked under the debt's lock, so a mark landing at the same moment is
     * seen.
     *
     * @param billDueDate the bill date the person said it pays, or null
     * @throws ConflictException {@code debt-already-paid-this-month}, with that payment's {@code
     *     amount} and {@code paidDate} in {@code params}
     */
    private void requireNotPaidByItsBill(
            UUID householdId, Debt debt, LocalDate paidDate, LocalDate billDueDate) {
        if (paidDate == null) {
            return;
        }
        paidByItsBill(householdId, debt, paidDate, billDueDate, false)
                .ifPresent(
                        found -> {
                            throw new ConflictException(
                                    ErrorCode.DEBT_ALREADY_PAID_THIS_MONTH,
                                    "the debt's bill already recorded the payment for that date",
                                    Map.<String, Object>of(
                                            "amount",
                                            found.amount().amount().toPlainString(),
                                            "paidDate",
                                            found.date().toString(),
                                            "dueDate",
                                            found.dueDate().toString()));
                        });
    }

    /**
     * The payment the debt's bill logged for the date this payment would claim (BillClaims, the
     * phase-2 review's follow-up 1): keyed on the occurrence, never the calendar month.
     */
    private Optional<LoggedOutsideBills> paidByItsBill(
            UUID householdId,
            Debt debt,
            LocalDate paidDate,
            LocalDate billDueDate,
            boolean towardAPlannedExtra) {
        if (towardAPlannedExtra) {
            return Optional.empty();
        }
        return claims.nearestDue(householdId, debt, paidDate, billDueDate, false)
                .or(() -> claims.nextDueAfterItsWindow(householdId, debt, paidDate))
                .flatMap(
                        due ->
                                claims.billPaymentFor(householdId, debt, due)
                                        .map(
                                                payment ->
                                                        new LoggedOutsideBills(
                                                                Money.of(
                                                                        payment.amount(),
                                                                        debt.currency()),
                                                                payment.paidDate(),
                                                                due)));
    }

    /**
     * What the debt's bill already recorded in the month of {@code paidDate} (today when null), for
     * the log-a-payment sheet to say plainly before the person logs another (#176 review, M1). Any
     * member.
     */
    @Transactional(readOnly = true)
    public Optional<LoggedOutsideBills> paidByItsBill(
            UUID actorId, UUID debtId, LocalDate paidDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = require(debtId, householdId);
        LocalDate date = paidDate == null ? balances.today() : paidDate;
        return paidByItsBill(householdId, debt, date, null, false);
    }

    /**
     * A payment that moved money, logged on a debt with a bill, also answers the bill's date in its
     * month (#176, G8), so the bill is not left due and paying it again from Bills does not take
     * the money out twice. The payment names the occurrence (one payment per occurrence) and the
     * occurrence is linked to the payment's row; deleting the payment returns the bill to due.
     */
    private void answerItsBill(UUID actorId, Debt debt, DebtPayment payment) {
        UUID billId = debt.billId().orElse(null);
        UUID row = payment.transactionId().orElse(null);
        if (billId == null || row == null) {
            return;
        }
        if (payment.plannedExtraId().isPresent()) {
            // An extra is on top of the regular payment: it answers no bill date (BillClaims).
            return;
        }
        UUID householdId = payment.householdId();
        // The date it claims, decided as it was written (decision 14), which may be in the next
        // month: the 31 December payment pays the 1 January date.
        LocalDate target = payment.claimedDueDate().orElse(null);
        if (target == null
                && claims.nearestBillDate(householdId, debt, payment.paidDate()).isPresent()) {
            // A bill date is near it, but none was open, or two were and nobody said which: it
            // marks none, rather than a date it may not pay.
            return;
        }
        // With no date near, the payment's month as before (#176, G8).
        YearMonth month = YearMonth.from(target != null ? target : payment.paidDate());
        bills.markPaidByItsDebtsPayment(
                        actorId,
                        billId,
                        month,
                        target,
                        Money.of(payment.amount(), debt.currency()),
                        payment.paidDate(),
                        row,
                        occurrence -> payments.existsForOccurrence(householdId, occurrence))
                .occurrenceId()
                .ifPresent(payment::markedItsBill);
    }

    /**
     * The debt's bill dates still due in the month of {@code paidDate} (today when null): what a
     * payment logged then would answer. Empty for a debt with no bill. Any member.
     */
    @Transactional(readOnly = true)
    public List<LocalDate> billDatesDue(UUID actorId, UUID debtId, LocalDate paidDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = require(debtId, householdId);
        LocalDate date = paidDate == null ? balances.today() : paidDate;
        return debt.billId()
                .map(
                        billId ->
                                bills.datesStillDue(
                                        actorId,
                                        billId,
                                        YearMonth.from(date),
                                        occurrence ->
                                                payments.existsForOccurrence(
                                                        householdId, occurrence)))
                .orElse(List.of());
    }

    /**
     * Records a completed weekly check-in's surplus against a debt, dated today, with provenance
     * {@code CHECK_IN} (docs/features/weekly-check-in.md, decision 5).
     *
     * <p><b>The same path as {@link #log}</b>: the role first, the debt through the household and
     * locked, the paid-off refusal, the shared cap, the same {@link #draft} split and the same
     * settle-or-reopen. Nothing moves at a bank; this is a plan record (ADR-0035).
     *
     * <p><b>No special case for its interest.</b> Slice 14 recorded the surplus principal-only,
     * keyed on this provenance, because the split then charged every payment a month of interest.
     * Under ADR-0043 it follows the general rule: principal only when the month's interest is
     * already booked, and carrying it when the surplus is the month's first payment — in which case
     * the regular payment later that month is all principal, so the month is still charged once.
     *
     * @throws ConflictException {@code debt-paid-off}, or {@code conflict} at the payment cap
     */
    @Transactional
    public DebtPaymentView logFromCheckIn(UUID actorId, UUID debtId, Money amount) {
        return logFromCheckIn(actorId, debtId, amount, null);
    }

    /**
     * The same, <b>paid from an account</b> (#88): with {@code paidFromAccountId} the surplus is
     * also recorded as money leaving that account, in the same database transaction. The account is
     * the one the person named when answering, re-read through the household and under its row lock
     * here, never trusted because the answer once held it.
     *
     * @param paidFromAccountId the account the surplus comes from, or null for the payment alone
     */
    @Transactional
    public DebtPaymentView logFromCheckIn(
            UUID actorId, UUID debtId, Money amount, UUID paidFromAccountId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        if (paidFromAccountId != null) {
            links.lockAccount(paidFromAccountId, household.id());
        }
        Debt debt = lock(debtId, household.id());
        requireNotSettled(debt);
        requireRoomForAPayment(payments, household.id(), debt.id());
        if (!amount.currency().equals(debt.currency()) || !amount.isPositive()) {
            throw new IllegalArgumentException("a check-in pays a positive amount in the debt's");
        }
        DebtPayment drafted =
                draft(debt, balances.today(), amount, PaymentProvenance.CHECK_IN).row();
        if (paidFromAccountId != null) {
            drafted.paidFrom(links.requireAccount(paidFromAccountId, household.id()).id());
            recordSpending(household, debt, drafted);
        }
        DebtPayment saved = save(drafted);
        settleOrReopen(debt);
        log.info(
                "debt payment recorded from a check-in householdId={} debtId={} paymentId={}"
                        + " byUserId={}",
                household.id(),
                debtId,
                saved.id(),
                actorId);
        return view(saved, debt.currency());
    }

    /**
     * Locks every one of {@code debtIds} that is this household's, in one global order, until the
     * transaction ends.
     *
     * <p>For a transaction that writes to more than one debt — a weekly check-in's completion,
     * which records a bill prompt's payment against one debt and the surplus against another. Each
     * write takes its debt's row lock on its own ({@link #lock}), in whatever order the writes
     * come, and two transactions taking the same two debts in opposite orders deadlock. Taking them
     * all here first, in the order {@link DebtLocks#lockOrder} gives, means every multi-debt writer
     * waits rather than deadlocks. A debt that is not this household's, or no longer exists, is
     * skipped: the write that names it answers for it.
     *
     * @throws org.springframework.transaction.IllegalTransactionStateException outside a
     *     transaction, where a lock is released at once and protects nothing
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockInOrder(UUID actorId, Collection<UUID> debtIds) {
        locks.lockInOrder(memberships.requireWriteAccess(actorId).household().id(), debtIds);
    }

    /**
     * Locks a planned extra a payment is about to count toward, <b>after</b> the debts and
     * <b>before</b> any bill: the one order is accounts (or cards), debts, planned extras, bills
     * (#172). A writer that also locks a bill (the bill attach of #170) takes it here first, so a
     * card payment counting toward the same planned extra can only wait for it, never deadlock.
     * Locking it again later in the same transaction is a no-op.
     *
     * @throws NotFoundException if it is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockPlannedExtraBeforeBills(UUID actorId, UUID plannedExtraId) {
        locks.lockPlannedExtra(
                plannedExtraId, memberships.requireWriteAccess(actorId).household().id());
    }

    /**
     * Locks the account a check-in's surplus will be recorded from, <b>before</b> any debt is
     * locked: the order is accounts, then debts, then bills (CardPaymentEffects).
     *
     * @throws NotFoundException if the account is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAccountFirst(UUID actorId, UUID accountId) {
        links.lockAccount(accountId, memberships.requireWriteAccess(actorId).household().id());
    }

    /**
     * What completed check-ins recorded against base-currency debts in a month: the term next
     * week's figure takes off {@code free(M)} (decision 1). A {@code VIEWER} may read it.
     */
    @Transactional(readOnly = true)
    public Money checkInPaymentsIn(UUID actorId, YearMonth period) {
        Household household = memberships.requireMembership(actorId).household();
        Currency base = household.baseCurrency();
        BigDecimal total =
                payments.checkInPaymentsBetween(
                        household.id(),
                        base.getCurrencyCode(),
                        period.atDay(1),
                        period.atEndOfMonth());
        return total == null ? Money.zero(base) : Money.of(total, base);
    }

    /**
     * Corrects a payment somebody recorded.
     *
     * <p>The stored interest stands and the principal takes the difference — see {@code
     * PaymentChanges}. A household editing its own payment record is not an attack; it is the
     * feature.
     *
     * <p><b>One exception, so a month is never charged twice</b> (ADR-0043): moving a payment that
     * carries interest into another month whose interest a different payment already carries makes
     * it principal only, exactly as a payment logged there would have been. The month it left is
     * then unbooked, and the next payment recorded in that month books it, as after a delete.
     * Moving a principal-only payment never gives it interest: that would be a split taken against
     * a balance from another day.
     */
    @Transactional
    public DebtPaymentView correct(
            UUID actorId, UUID debtId, UUID paymentId, PaymentChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        // Rows before the debt (the lock order), all in the one order rows are locked in: the row
        // the payment names now, read without a lock only to learn which to take, so the
        // after-check below (#170) runs while nobody can change the row; the row a correction
        // re-points it at; and the rows of the held dates it claims or may claim, which moving it
        // may release (the review of 993b8a2f, N2), as a delete takes them.
        UUID namedBefore =
                payments.findOne(household.id(), debtId, paymentId)
                        .filter(found -> !found.recordedTransaction())
                        .flatMap(DebtPayment::transactionId)
                        .orElse(null);
        Set<UUID> toLock = new HashSet<>();
        if (namedBefore != null) {
            toLock.add(namedBefore);
        }
        if (changes.transactionId() instanceof Change.SetTo<UUID> linking) {
            toLock.add(linking.value());
        }
        debts.findByIdAndHouseholdId(debtId, household.id())
                .ifPresent(
                        read ->
                                payments.findOne(household.id(), debtId, paymentId)
                                        .ifPresent(
                                                found ->
                                                        toLock.addAll(
                                                                heldRows(
                                                                        household.id(),
                                                                        read,
                                                                        datesHeldFor(
                                                                                household.id(),
                                                                                read,
                                                                                found)))));
        Set<UUID> lockedRows = links.lockTransactionsInOrder(toLock, household.id());
        Debt debt = lock(debtId, household.id());
        DebtPayment payment = requirePaymentReadBefore(household.id(), debt.id(), paymentId);
        // The held dates it claims or may claim before the edit, read again under the debt's lock.
        Set<LocalDate> heldBefore = datesHeldFor(household.id(), debt, payment);
        requireHeldRowsLocked(household.id(), debt, heldBefore, lockedRows);
        if (!payment.recordedTransaction()
                && !Objects.equals(payment.transactionId().orElse(null), namedBefore)) {
            // Re-pointed by someone else between the read and the debt's lock: try again.
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the payment changed since it was read");
        }
        requireNotFromACardPayment(payment);
        requireOnlyANoteOnABankCorrection(payment, changes);
        if (changes.transactionId() instanceof Change.SetTo<UUID>
                && heldAtACard(household.id(), debt)) {
            // A row named as a card-held debt's payment would pay the debt down and leave the
            // card's items and bill unpaid (#176 review, F3, through the correction).
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this debt is paid by paying the card",
                    Map.of("field", "transactionId", "reason", "pay-the-card"));
        }
        Currency currency = debt.currency();

        requireCurrentVersion(payment.version(), changes.version());
        LocalDate beforeCorrection = payment.paidDate();
        // A transaction the payment recorded, or is now one half of a transfer, is not repointed
        // from here: it is the payment's own, and moving it would leave the old account debited.
        requireRecordedLinkUntouched(payment, changes);
        boolean owns = ownsTransaction(household.id(), payment);

        // The planned extra link is decided first and written last (ADR-0057). Deciding it needs a
        // query, and a query flushes whatever this method has changed so far: with the amount
        // lowered below a part still recorded, the flush would meet the table's check and answer
        // 500 rather than 422. So the old link is released before anything moves, and the one the
        // payment ends with is set after everything has.
        UUID linkedTo = linkAfter(changes, payment);
        // A client that predates planned extras does not mention the link, and an edit of the date
        // or the amount must keep working for it: the link follows the payment where it can (the
        // part is capped at a lowered amount) and is dropped where it cannot (the payment moved
        // to another month). Only a client that sets the link is refused.
        boolean linkMentioned =
                !(changes.plannedExtraId() instanceof Change.Unchanged<UUID>)
                        || !(changes.plannedExtraPart() instanceof Change.Unchanged<String>);
        DebtPlannedExtra extra = null;
        BigDecimal othersLinked = BigDecimal.ZERO;
        if (linkedTo != null) {
            extra = locks.lockPlannedExtra(linkedTo, household.id());
            if (!linkMentioned
                    && changes.paidDate() != null
                    && !extra.month().equals(YearMonth.from(changes.paidDate()))) {
                extra = null;
                linkedTo = null;
            } else {
                othersLinked = othersLinkedTo(linkedTo, household.id(), payment.id());
            }
        }
        String partText = partAfter(changes, payment, linkedTo);
        if (!linkMentioned && linkedTo != null && changes.amount() != null) {
            Money lowered =
                    AmountText.parse(
                            changes.amount(), currency, AmountText.Sign.POSITIVE, "amount");
            if (payment.plannedExtraPart().isPresent()
                    && payment.plannedExtraPart().get().compareTo(lowered.amount()) > 0) {
                partText = lowered.amount().toPlainString();
            }
        }
        if (payment.plannedExtraId().isPresent()) {
            payment.fulfils(null, null);
        }

        if (changes.paidDate() != null) {
            LocalDate moved = requireNotInTheFuture(changes.paidDate(), "paidDate");
            if (!moved.equals(beforeCorrection)
                    && !changes.confirmSecondPayment()
                    && linkedTo == null
                    && isAHandPayment(payment, changes.transactionId())) {
                // Moved onto a date its bill already paid: the same question a payment logged
                // there is asked (M1), under the same debt lock and the same claim rules.
                requireNotPaidByItsBill(
                        household.id(),
                        debt,
                        moved,
                        claimStillPayable(household.id(), debt, payment, moved));
            }
            YearMonth into = YearMonth.from(moved);
            boolean leavesItsMonth = !into.equals(YearMonth.from(payment.paidDate()));
            if (!moved.equals(beforeCorrection) && linkedTo == null) {
                decideAgainOnItsNewDate(household.id(), debt, payment, moved);
            }
            payment.on(moved);
            if (leavesItsMonth
                    && payment.interest().signum() != 0
                    && MonthInterest.isBooked(
                            debt.id(),
                            into,
                            rowsIn(household.id(), debt.id(), into),
                            payment.id())) {
                payment.carryNoInterest(currency);
            }
        }
        if (changes.amount() != null) {
            payment.correctAmount(
                    AmountText.parse(
                            changes.amount(), currency, AmountText.Sign.POSITIVE, "amount"));
        }
        switch (changes.transactionId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> payment.settledBy(null);
            case Change.SetTo<UUID> settled ->
                    payment.settledBy(
                            link(
                                    linkedRow(settled.value(), household, currency).id(),
                                    household.id(),
                                    payment.id()));
        }
        switch (changes.paidFromAccountId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> payment.paidFrom(null);
            case Change.SetTo<UUID> from ->
                    payment.paidFrom(links.requireAccount(from.value(), household.id()).id());
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> payment.annotate(null);
            case Change.SetTo<String> written -> payment.annotate(written.value());
        }
        LocalDate datedBefore = beforeCorrection;
        if (owns && (changes.amount() != null || changes.paidDate() != null)) {
            // The spending follows the payment's amount and date, unless the bank has had its say.
            transactions.amendRecordedConservatively(
                    household.id(),
                    payment.transactionId().orElseThrow(),
                    payment.paidDate(),
                    Money.of(payment.amount(), currency).negated(),
                    payees.getOrCreate(household, debt.name()).id(),
                    ErrorCode.DEBT_PAYMENT_TRANSACTION_LINKED);
            if (payment.billOccurrenceId().isPresent()) {
                // The bill date it answered with that row says what the row now pays (#176).
                bills.followRow(
                        household.id(),
                        payment.transactionId().orElseThrow(),
                        Money.of(payment.amount(), currency),
                        datedBefore,
                        payment.paidDate());
            }
        }

        if (extra != null) {
            payment.fulfils(
                    extra.id(),
                    requireLinkable(
                            household,
                            debt,
                            extra,
                            Money.of(payment.amount(), currency),
                            payment.paidDate(),
                            partText,
                            Money.of(othersLinked, currency)));
        }
        // Both changes applied, then checked, as a log checks (#170): a payment that names a row
        // is never more than that row, whether its amount grew or it now names a smaller one.
        if (!payment.recordedTransaction() && payment.transactionId().isPresent()) {
            requireCoveredBy(
                    links.requireTransactionRow(payment.transactionId().get(), household.id()),
                    Money.of(payment.amount(), currency));
        }

        DebtPayment saved = save(payment);
        settleOrReopen(debt);
        if (!heldBefore.isEmpty()) {
            // A date, amount or planned-extra edit that leaves a held date it claimed, or may have,
            // releases it, as deleting the payment would (the review of 993b8a2f, N2).
            Set<LocalDate> released = new HashSet<>(heldBefore);
            released.removeAll(datesHeldFor(household.id(), debt, saved));
            recordHeldBankPayments(actorId, household, debt, released, lockedRows);
        }
        log.info(
                "debt payment corrected householdId={} debtId={} paymentId={} byUserId={}",
                household.id(),
                debtId,
                paymentId,
                actorId);
        return view(saved, currency);
    }

    /**
     * A row a payment recorded, edited in Transactions (#176, G5): its debt is locked before the
     * row is, the order a correction of the payment takes them in (debts, then the row it amends),
     * and after the card the row is on, when it is on one (cards, then debts).
     *
     * <p><b>Lock order and its one inversion (#176 review, F4).</b> A ledger edit or delete takes
     * the card, then the debts, then the row, then the bill. An automatic mark (the statement name,
     * a charge rule, Needs you's Mark paid) takes the row, then the debt, then the bill, because
     * which debt it pays is known only once the row is held. The two cannot both be made to wait in
     * one order, so the edit does not try: the debts its row dates are read here, before the row's
     * lock, and read again once the row is held ({@link #requireDebtsUnchanged}). A payment an
     * automatic mark logged in between is a {@code 409 stale-version}, and the person tries again,
     * never a debt changed without its lock.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Touching touching) {
        // Every debt the row dates a payment of: one it recorded, and one a bill's mark logged with
        // it, which a delete may take back ({@link #on(LedgerRowChange.Deleting)}).
        List<UUID> debtIds =
                payments.findDatedBy(touching.householdId(), touching.transactionId()).stream()
                        .map(DebtPayment::debtId)
                        .distinct()
                        .toList();
        HeldForRow.remember(touching.transactionId(), debtIds);
        if (!debtIds.isEmpty()) {
            // The card the row is on first, then the debts (#176 review, L1).
            links.holdCardOf(touching.transactionId(), touching.householdId());
            locks.lockInOrder(touching.householdId(), debtIds);
        }
    }

    /**
     * Once the row is held: every debt it dates a payment of was locked by {@link
     * #on(LedgerRowChange.Touching)}, or the edit is refused (F4).
     *
     * @throws ConflictException {@code stale-version}
     */
    private void requireDebtsUnchanged(UUID householdId, UUID transactionId) {
        Set<UUID> held = HeldForRow.held(transactionId);
        boolean changed =
                payments.findDatedBy(householdId, transactionId).stream()
                        .map(DebtPayment::debtId)
                        .anyMatch(debtId -> !held.contains(debtId));
        if (changed) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION,
                    "a payment was logged with this row a moment ago; try again");
        }
    }

    /**
     * The debts a ledger edit locked for one row, kept for the rest of its database transaction so
     * the re-read after the row's lock can compare (F4). Thread- and transaction-bound; unbound
     * when the transaction completes.
     */
    private static final class HeldForRow {

        private static final String KEY = HeldForRow.class.getName();

        private HeldForRow() {}

        @SuppressWarnings("unchecked")
        static void remember(UUID transactionId, List<UUID> debtIds) {
            if (!TransactionSynchronizationManager.isSynchronizationActive()) {
                return;
            }
            Map<UUID, Set<UUID>> map =
                    (Map<UUID, Set<UUID>>) TransactionSynchronizationManager.getResource(KEY);
            if (map == null) {
                Map<UUID, Set<UUID>> fresh = new HashMap<>();
                map = fresh;
                TransactionSynchronizationManager.bindResource(KEY, fresh);
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCompletion(int status) {
                                TransactionSynchronizationManager.unbindResourceIfPossible(KEY);
                            }
                        });
            }
            map.computeIfAbsent(transactionId, id -> new HashSet<>()).addAll(debtIds);
        }

        /** What was locked for the row; everything when nothing was remembered (no edit). */
        @SuppressWarnings("unchecked")
        static Set<UUID> held(UUID transactionId) {
            Object map = TransactionSynchronizationManager.getResource(KEY);
            if (!(map instanceof Map<?, ?> found) || !found.containsKey(transactionId)) {
                return Everything.SET;
            }
            return ((Map<UUID, Set<UUID>>) map).get(transactionId);
        }
    }

    /** A set that holds every debt: the check is for edits that took their locks first. */
    private static final class Everything extends AbstractSet<UUID> {

        static final Set<UUID> SET = new Everything();

        @Override
        public boolean contains(Object o) {
            return true;
        }

        @Override
        public Iterator<UUID> iterator() {
            return Collections.emptyIterator();
        }

        @Override
        public int size() {
            return 0;
        }
    }

    /**
     * The debt payment follows its row when the row is edited in Transactions (#176, G5): the
     * payment that recorded the row, and the one a bill's mark logged with it, take the row's new
     * amount and date, so the debt is paid down by what left the account. A payment that only names
     * a row (#170) is refused before this, by {@code TransactionSplits}.
     *
     * <p>Following is refused where it would break the payment: a row that turns into money in, and
     * a move into another month while the payment counts toward that month's planned extra.
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code plan-row-direction}
     * @throws ConflictException {@code transaction-counts-toward-a-planned-extra}
     */
    @EventListener
    @Order(10)
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Amended amended) {
        Transaction row = amended.row();
        requireDebtsUnchanged(amended.householdId(), row.id());
        boolean amountMoved = row.amount().compareTo(amended.previousAmount()) != 0;
        boolean dateMoved = !row.date().equals(amended.previousDate());
        if (!amountMoved && !dateMoved) {
            return;
        }
        UUID householdId = amended.householdId();
        List<DebtPayment> following =
                payments.findDatedBy(householdId, row.id()).stream()
                        .filter(
                                payment ->
                                        payment.recordedTransaction()
                                                || row.id()
                                                        .equals(
                                                                payment.planLinkTransactionId()
                                                                        .orElse(null)))
                        .toList();
        if (following.isEmpty()) {
            return;
        }
        if (row.amount().signum() >= 0) {
            throw LedgerRowChange.directionKept();
        }
        if (dateMoved) {
            LedgerRowChange.requireNotInTheFuture(row.date(), balances.now());
        }
        boolean leavesItsMonth =
                !YearMonth.from(row.date()).equals(YearMonth.from(amended.previousDate()));
        if (leavesItsMonth
                && following.stream().anyMatch(payment -> payment.plannedExtraId().isPresent())) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_COUNTS_TOWARD_A_PLANNED_EXTRA,
                    "a planned extra counts this payment; change its date on the debt");
        }
        locks.lockInOrder(householdId, following.stream().map(DebtPayment::debtId).toList());
        for (DebtPayment found : following) {
            Debt debt = lock(found.debtId(), householdId);
            Currency currency = debt.currency();
            if (dateMoved) {
                YearMonth into = YearMonth.from(row.date());
                found.on(row.date());
                if (leavesItsMonth
                        && found.interest().signum() != 0
                        && MonthInterest.isBooked(
                                debt.id(),
                                into,
                                rowsIn(householdId, debt.id(), into),
                                found.id())) {
                    found.carryNoInterest(currency);
                }
            }
            if (amountMoved) {
                Money paid = Money.of(row.amount().negate(), currency);
                Money toward =
                        found.recordedTransaction()
                                ? paid
                                : towardTheLoan(debt, found.paidDate(), paid);
                if (!toward.isPositive()) {
                    throw new ConflictException(
                            ErrorCode.TRANSACTION_PAYS_A_DEBT,
                            "nothing of this amount would go to the loan; remove the payment");
                }
                if (found.plannedExtraPart().isPresent()
                        && found.plannedExtraPart().get().compareTo(toward.amount()) > 0) {
                    UUID extra = found.plannedExtraId().orElseThrow();
                    found.fulfils(extra, toward);
                }
                found.correctAmount(toward);
            }
            save(found);
            settleOrReopen(debt);
            log.info(
                    "debt payment followed its row householdId={} debtId={} paymentId={}",
                    householdId,
                    debt.id(),
                    found.id());
        }
    }

    /**
     * The row a bill was marked paid by automatically is deleted in Transactions (#176 review, L2):
     * the bill date returns to due with it ({@code BillOccurrence#transactionRemoved}), so the
     * payment the mark logged on the debt goes too, and the debt is paid down by nothing that is no
     * longer there. A date a person marked by hand stays paid, and so does its payment. The debts
     * were locked when the delete began ({@link #on(LedgerRowChange.Touching)}), before the bill.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Deleting deleting) {
        UUID householdId = deleting.householdId();
        requireDebtsUnchanged(householdId, deleting.transactionId());
        for (DebtPayment payment : payments.findDatedBy(householdId, deleting.transactionId())) {
            boolean loggedByTheMark =
                    payment.transactionId().isEmpty()
                            && deleting.transactionId()
                                    .equals(payment.planLinkTransactionId().orElse(null))
                            && payment.billOccurrenceId()
                                    .map(id -> links.requireOccurrence(id, householdId))
                                    .filter(
                                            occurrence ->
                                                    occurrence.status() == OccurrenceStatus.DUE)
                                    .isPresent();
            if (!loggedByTheMark) {
                continue;
            }
            Debt debt = lock(payment.debtId(), householdId);
            payments.delete(payment);
            settleOrReopen(debt);
            log.info(
                    "debt payment taken back with its row householdId={} debtId={} paymentId={}",
                    householdId,
                    debt.id(),
                    payment.id());
        }
    }

    /**
     * What of a bill's payment went to the loan (ADR-0047): the amount less the debt's escrow,
     * insurance and fees in the payment's month, or, while the split needs confirming, no more than
     * the minimum per payment. The whole amount for a debt whose bill carries nothing else.
     */
    private Money towardTheLoan(Debt debt, LocalDate paidDate, Money amount) {
        OwnPayments own = balances.factsFor(debt).monthly().ownIn(YearMonth.from(paidDate));
        OwnPayments.BillSplit split = own.split();
        if (split == null) {
            return amount;
        }
        if (own.billAmountOn() != null) {
            split = split.withBillAmount(own.billAmountOn().apply(paidDate));
        }
        return split.towardTheLoanOf(amount);
    }

    /**
     * The payments dated by this ledger row move to the bank's date with it ("Same one",
     * docs/features/bank-connections.md rule 28b), under the month-interest rule of {@link
     * #correct}. A planned extra of a month left behind is let go. The row is the caller's to move.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void followBankDate(UUID householdId, UUID transactionId, LocalDate bankDate) {
        List<DebtPayment> dated = payments.findDatedBy(householdId, transactionId);
        // Every debt first, in the one order debts are locked in.
        locks.lockInOrder(householdId, dated.stream().map(DebtPayment::debtId).toList());
        for (DebtPayment found : dated) {
            Debt debt = lock(found.debtId(), householdId);
            YearMonth into = YearMonth.from(bankDate);
            boolean leavesItsMonth = !into.equals(YearMonth.from(found.paidDate()));
            if (leavesItsMonth) {
                found.fulfils(null, null);
            }
            found.on(bankDate);
            if (leavesItsMonth
                    && found.interest().signum() != 0
                    && MonthInterest.isBooked(
                            debt.id(), into, rowsIn(householdId, debt.id(), into), found.id())) {
                found.carryNoInterest(debt.currency());
            }
            save(found);
            settleOrReopen(debt);
        }
    }

    /**
     * Removes a payment.
     *
     * <p>The balance moves back, because it was derived from this row and no other. A transaction
     * the payment <b>recorded</b> (#88) is deleted with it; one it merely named was pointed at, not
     * owned, and is left alone.
     *
     * <p><b>Deleting the payment that carried a month's interest un-books that month</b>
     * (ADR-0043). The other payments in it keep their stored principal-only splits — history is not
     * rewritten — and the next payment recorded in that month carries the interest again. If none
     * is, the month stands uncharged until a statement says otherwise, and the confirmation's
     * correction row is where the difference shows. It is never charged twice.
     */
    @Transactional
    public void delete(UUID actorId, UUID debtId, UUID paymentId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Set<UUID> heldRows = lockHeldRowsFor(householdId, debtId, paymentId);
        Debt debt = lock(debtId, householdId);
        DebtPayment payment = requirePaymentReadBefore(householdId, debt.id(), paymentId);
        requireNotFromACardPayment(payment);
        // The dates this payment claims or may claim, worked out before it is gone (N1): only
        // those can be the bank's to record now. Any other held date is Needs you's to ask.
        Set<LocalDate> heldFor = datesHeldFor(householdId, debt, payment);
        requireHeldRowsLocked(householdId, debt, heldFor, heldRows);
        boolean owns = ownsTransaction(householdId, payment);
        UUID recorded = payment.transactionId().orElse(null);
        if (payment.markedItsBill() && recorded != null) {
            // The bill date this payment marked paid with its row goes back to due (#176, V93),
            // whether the payment recorded the row or named the bank's: undo takes back what the
            // payment did, and only that.
            bills.releaseTransaction(actorId, recorded);
        }
        payments.delete(payment);
        settleOrReopen(debt);
        recordHeldBankPayments(actorId, membership.household(), debt, heldFor, heldRows);
        if (owns) {
            // Undoing the payment takes back the spending it wrote, unless the bank has had its
            // say since (reconciled, or taken over by an import's Same one: 409, as an edit is);
            // never one it was merely linked to, and never one that is now half of a transfer.
            transactions.deleteRecordedUnlessSettled(
                    householdId, recorded, ErrorCode.DEBT_PAYMENT_TRANSACTION_LINKED);
        }
        log.info(
                "debt payment deleted householdId={} debtId={} paymentId={} byUserId={}"
                        + " deletedRecordedTransaction={}",
                householdId,
                debtId,
                paymentId,
                actorId,
                owns);
    }

    /**
     * {@link #log(UUID, UUID, NewDebtPayment, Currency)} for a payment that linking {@code charge}
     * to a bill asked for (#112), by an attach or by the check-in's ATTACH answer: the same
     * payment, naming that charge, which is what unlinking exactly that charge takes back and
     * nothing else.
     *
     * @return the payment as it now stands, or null when nothing went to the loan
     */
    @Transactional
    public DebtPaymentView logForPlanLink(
            UUID actorId, UUID debtId, NewDebtPayment requested, Currency expected, UUID charge) {
        DebtPaymentView logged = log(actorId, debtId, requested, expected);
        if (logged == null) {
            return null;
        }
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        DebtPayment payment = requirePayment(householdId, debtId, logged.id());
        payment.loggedByLinking(charge);
        DebtPayment saved = payments.saveAndFlush(payment);
        Currency currency =
                expected != null
                        ? expected
                        : debts.findByIdAndHouseholdId(debtId, householdId)
                                .orElseThrow(() -> new NotFoundException("no such debt"))
                                .currency();
        return view(saved, currency);
    }

    /**
     * Whether a payment already answers this bill occurrence, however it was logged: the one-per-
     * occurrence rule, so a writer can answer idempotently rather than with a conflict (#127).
     */
    @Transactional(readOnly = true)
    public boolean hasPaymentForOccurrence(UUID actorId, UUID occurrenceId) {
        return payments.existsForOccurrence(
                memberships.requireMembership(actorId).household().id(), occurrenceId);
    }

    /**
     * Takes back the payment that names {@code charge} for this occurrence (#112): linked to the
     * occurrence, recording no transaction. For re-stating a paid occurrence, which then logs it
     * afresh; un-paying and deleting the charge take every payment the occurrence logged ({@link
     * #deleteLoggedForOccurrence}). Each is removed as {@link #delete} removes it, under the debt's
     * lock and with the debt re-settled. Run before the bill is locked.
     *
     * <p>The locks of the payments' debts are taken together with {@code alsoLock} (a debt the
     * caller will write next) in one global order, so no writer locks two debts out of it.
     *
     * @return how many were removed
     */
    @Transactional
    public int deleteLoggedByLinking(
            UUID actorId, UUID occurrenceId, UUID charge, Collection<UUID> alsoLock) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        List<DebtPayment> logged = payments.findLoggedByLinking(householdId, occurrenceId, charge);
        Set<UUID> toLock = new HashSet<>(alsoLock);
        logged.forEach(payment -> toLock.add(payment.debtId()));
        if (!toLock.isEmpty()) {
            locks.lockInOrder(householdId, toLock);
        }
        int removed = 0;
        for (DebtPayment payment : logged) {
            deleteNamingAnOccurrence(actorId, payment);
            removed++;
        }
        return removed;
    }

    /**
     * Takes back whatever this occurrence itself logged, because the bill is no longer paid (#113):
     * the payment that answers the occurrence and records no transaction of its own, whether a
     * "Mark paid", an attach or a check-in wrote it. A payment a person added on the debt itself
     * answers no occurrence and is never touched. Each is removed as {@link #delete} removes it, so
     * the debt is re-settled and the balance returns. Run before the bill is locked.
     *
     * @param alsoLock a debt to lock with the payments' own, in one global order: the bill's, so
     *     that a writer logging on it has committed, and is seen here, or waits
     * @return how many were removed
     */
    @Transactional
    public int deleteLoggedForOccurrence(
            UUID actorId, UUID occurrenceId, Collection<UUID> alsoLock) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Set<UUID> toLock = new HashSet<>(alsoLock);
        toLock.addAll(payments.findDebtIdsForOccurrence(householdId, occurrenceId));
        if (!toLock.isEmpty()) {
            locks.lockInOrder(householdId, toLock);
        }
        int removed = 0;
        for (DebtPayment payment : payments.findLoggedForOccurrence(householdId, occurrenceId)) {
            deleteNamingAnOccurrence(actorId, payment);
            removed++;
        }
        return removed;
    }

    /**
     * {@link #delete} for {@link #deleteLoggedByLinking} and {@link #deleteLoggedForOccurrence},
     * which call it with the debts already locked. That is safe only because these payments name
     * their occurrence: {@link #datesHeldFor} is empty for such a payment, so {@code delete} locks
     * no held row ({@link #lockHeldRowsFor}) and records no held bank payment. A payment that named
     * none would have its held rows locked after its debt, the order inverted against an automatic
     * mark (rows, then the debt), so it is refused here rather than deleted (the security review of
     * de30c0e5). Both queries select by occurrence, so this never fires today.
     */
    private void deleteNamingAnOccurrence(UUID actorId, DebtPayment payment) {
        if (payment.billOccurrenceId().isEmpty()) {
            throw new IllegalStateException(
                    "only a payment naming its occurrence is deleted with its debt already locked");
        }
        delete(actorId, payment.debtId(), payment.id());
    }

    /**
     * "Yes, that was it": this payment, logged by hand, pays that bill date (V94). Nothing is
     * logged and no money moves. Under the debt's lock; a repeat is the same answer.
     *
     * @throws NotFoundException for a debt or payment not this household's
     * @throws InvalidRequestException {@code validation-failed} naming {@code dueDate} when the
     *     date is not one of the bill's near the payment
     */
    @Transactional
    public void claimBillDate(UUID actorId, UUID debtId, UUID paymentId, LocalDate dueDate) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Debt debt = lock(debtId, householdId);
        DebtPayment payment = requirePayment(householdId, debt.id(), paymentId);
        if (payment.billOccurrenceId().isPresent()
                || payment.plannedExtraId().isPresent()
                // A payment the person called extra claims no date (V96): a guard, since no
                // question offers one today.
                || payment.isExtraPayment()
                // Any of the bill's own dates: the link asked about may be months from the payment.
                || !claims.isOneOfItsDates(householdId, debt, dueDate)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this payment cannot pay that bill date",
                    Map.of("field", "dueDate"));
        }
        payment.claims(dueDate);
        save(payment);
        log.info(
                "debt payment claims its bill date householdId={} debtId={} paymentId={}"
                        + " byUserId={}",
                householdId,
                debtId,
                paymentId,
                actorId);
    }

    /**
     * Takes back {@link #claimBillDate}: the date is undecided again (V100). Nothing moves, unless
     * the bank's row for that date was held back for this payment and nothing else may now be it:
     * then the bank's payment is recorded, as the automatic mark would have (M2). While the payment
     * may still be that date's, Needs you asks again.
     */
    @Transactional
    public void unclaimBillDate(UUID actorId, UUID debtId, UUID paymentId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Set<UUID> heldRows = lockHeldRowsFor(householdId, debtId, paymentId);
        Debt debt = lock(debtId, householdId);
        DebtPayment payment = requirePaymentReadBefore(householdId, debt.id(), paymentId);
        if (payment.claimedDueDate().isEmpty()) {
            throw new ConflictException(ErrorCode.CONFLICT, "this payment claims no bill date");
        }
        Set<LocalDate> heldFor = datesHeldFor(householdId, debt, payment);
        requireHeldRowsLocked(householdId, debt, heldFor, heldRows);
        payment.unclaim();
        save(payment);
        recordHeldBankPayments(actorId, membership.household(), debt, heldFor, heldRows);
    }

    /**
     * Before the debt's lock, for a payment logged by hand that is about to be deleted, to give up
     * its claim, or to be corrected: locks the rows of the bill dates it claims or may claim that
     * an automatic mark held the debt's pay-down back on (V95), in the automatic mark's order
     * (rows, then the debt), so that {@link #recordHeldBankPayments} can record one under the same
     * locks. Read without the debt's lock, so {@link #requireHeldRowsLocked} reads it again under
     * it.
     *
     * @return the rows locked; empty when the payment claims and may claim no held date
     */
    private Set<UUID> lockHeldRowsFor(UUID householdId, UUID debtId, UUID paymentId) {
        Debt debt = debts.findByIdAndHouseholdId(debtId, householdId).orElse(null);
        DebtPayment payment =
                debt == null ? null : payments.findOne(householdId, debtId, paymentId).orElse(null);
        if (payment == null) {
            return Set.of();
        }
        return links.lockTransactionsInOrder(
                heldRows(householdId, debt, datesHeldFor(householdId, debt, payment)), householdId);
    }

    /**
     * The bill dates a payment logged by hand claims or may claim ({@link BillClaims}): the only
     * held dates deleting it, taking back its claim or moving it can release (the review of
     * 993b8a2f, N1). A payment the bill logged, toward a planned extra, called extra, or on a debt
     * with no bill claims none.
     */
    private Set<LocalDate> datesHeldFor(UUID householdId, Debt debt, DebtPayment payment) {
        // Empty for a payment naming its occurrence: deleteNamingAnOccurrence relies on it.
        if (payment.billOccurrenceId().isPresent() || debt.billId().isEmpty()) {
            return Set.of();
        }
        Set<LocalDate> dates = new HashSet<>();
        claims.claimedDue(householdId, debt, payment).ifPresent(dates::add);
        claims.possibleDue(householdId, debt, payment).ifPresent(dates::add);
        dates.addAll(claims.undecidedDates(householdId, debt, payment));
        return dates;
    }

    /**
     * The rows of the debt's held dates among {@code dates}, but never a row that dates a payment
     * of this debt (a hand payment re-pointed at the bank's row): a ledger edit of that row takes
     * the debt before the row (cards, debts, the row), so locking it here first would invert that
     * order (the review of 993b8a2f, N5). Such a date is left to Needs you.
     */
    private List<UUID> heldRows(UUID householdId, Debt debt, Set<LocalDate> dates) {
        if (dates.isEmpty()) {
            return List.of();
        }
        // Values, not entities: read again under the debt's lock (requireHeldRowsLocked), an entity
        // this transaction already holds would hide a mark committed in between (N4).
        return claims.heldRowsNow(householdId, debt).stream()
                .filter(held -> dates.contains(held.dueDate()))
                .map(HeldBillDate::transactionId)
                .filter(
                        row ->
                                payments.findDatedBy(householdId, row).stream()
                                        .noneMatch(dated -> dated.debtId().equals(debt.id())))
                .toList();
    }

    /**
     * Under the debt's lock: every held row of {@code dates} was locked first. An automatic mark
     * that held one of them back between the read and the debt's lock has committed by now, and its
     * row is not held here: {@code 409 record-busy}, and the client tries again, rather than a date
     * left with nothing recorded and nothing asked (the review of 993b8a2f, N4).
     */
    private void requireHeldRowsLocked(
            UUID householdId, Debt debt, Set<LocalDate> dates, Set<UUID> locked) {
        for (UUID row : heldRows(householdId, debt, dates)) {
            if (!locked.contains(row)) {
                throw new ConflictException(
                        ErrorCode.RECORD_BUSY, "the bill was marked paid meanwhile; try again");
            }
        }
    }

    /**
     * The review of 84ae9df9, M2, narrowed by the review of 993b8a2f (N1): a payment logged by hand
     * that claimed {@code dates}, or may have, is gone, claims them no longer, or was moved off
     * them. For each such date an automatic mark held the pay-down back on, still with no payment,
     * under the row's lock and the debt's: when nothing logged by hand claims it or may, and the
     * bill still pays the debt down by itself, the bank's payment is recorded now, as the automatic
     * mark would have recorded it (its amount, dated on the row, naming the row), so undo of that
     * is the payment's own delete, and the hold is spent. Otherwise Needs you asks. A held date
     * this payment never claimed is never recorded here: Needs you asks about it ("Record it on
     * {debt}?"), so a payment deleted once never comes back.
     */
    private void recordHeldBankPayments(
            UUID actorId,
            Household household,
            Debt debt,
            Set<LocalDate> dates,
            Set<UUID> lockedRows) {
        UUID householdId = household.id();
        if (dates.isEmpty()
                || !claims.paysDownByItself(householdId, debt, household.baseCurrency())) {
            return;
        }
        LocalDate today = balances.today();
        for (BillOccurrence held : claims.heldDates(householdId, debt)) {
            UUID row = held.transactionId().orElse(null);
            BigDecimal charge = held.actualAmount().orElse(null);
            if (!dates.contains(held.dueDate())
                    || row == null
                    || charge == null
                    || charge.signum() <= 0
                    || !lockedRows.contains(row)) {
                continue;
            }
            LocalDate rowDate = held.paidDate().orElse(held.dueDate());
            // The one rule, as every door asks it (decision 10): anything else on the loan that
            // answers the date or may be this row's payment leaves it held, and Needs you asks.
            if (claims.verdict(
                                    householdId,
                                    debt,
                                    held.billId(),
                                    held.dueDate(),
                                    rowDate,
                                    row,
                                    charge)
                            .answer()
                    != BillClaims.Answer.NONE) {
                continue;
            }
            DebtPaymentView recorded =
                    logForPlanLink(
                            actorId,
                            debt.id(),
                            new NewDebtPayment(
                                    rowDate.isAfter(today) ? today : rowDate,
                                    charge.toPlainString(),
                                    null,
                                    held.id(),
                                    null,
                                    null),
                            household.baseCurrency(),
                            row);
            log.info(
                    "the bank's payment held for a hand payment is recorded householdId={}"
                            + " debtId={} occurrenceId={} logged={}",
                    householdId,
                    debt.id(),
                    held.id(),
                    recorded != null);
        }
    }

    /**
     * The bill dates still open near a payment on {@code paidDate} (today when null) when two or
     * more are, nearest first ({@link BillClaims#openClaim}): the log form asks "Which bill date is
     * this for?", since the claim is decided as the payment is written and never again. Empty for
     * one or none. Any member.
     */
    @Transactional(readOnly = true)
    public List<LocalDate> billDatesNear(UUID actorId, UUID debtId, LocalDate paidDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = require(debtId, householdId);
        LocalDate date = paidDate == null ? balances.today() : paidDate;
        return claims.openClaim(householdId, debt, date).choices();
    }

    /**
     * The next open bill date a payment on {@code paidDate} may pay when no date near it is still
     * open (BillClaims' possible tier): the log form asks "Is this the {date} payment?". Empty for
     * a debt with no bill, or a payment with an open date near it. Any member.
     */
    @Transactional(readOnly = true)
    public Optional<LocalDate> possibleDueDate(UUID actorId, UUID debtId, LocalDate paidDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = require(debtId, householdId);
        LocalDate date = paidDate == null ? balances.today() : paidDate;
        return claims.possibleDue(householdId, debt, date, null, false);
    }

    /**
     * A payment logged by hand, answering no bill and toward no planned extra, that pays this
     * debt's bill date ({@link BillClaims#handPaymentFor}): it may be the payment a bill is about
     * to record, so the client asks unticked. Any member.
     */
    @Transactional(readOnly = true)
    public Optional<LoggedOutsideBills> handPaymentFor(
            UUID actorId, UUID debtId, LocalDate dueDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Debt debt = debts.findByIdAndHouseholdId(debtId, householdId).orElse(null);
        if (debt == null) {
            return Optional.empty();
        }
        return claims.loggedFor(householdId, debt, dueDate)
                .map(
                        payment ->
                                new LoggedOutsideBills(
                                        Money.of(payment.amount(), debt.currency()),
                                        payment.paidDate(),
                                        dueDate));
    }

    /** What {@link #handPaymentFor} answers with. Redacted: an amount is somebody's money. */
    public record LoggedOutsideBills(Money amount, LocalDate date, LocalDate dueDate) {

        /** One that names no bill date. */
        public LoggedOutsideBills(Money amount, LocalDate date) {
            this(amount, date, null);
        }

        @Override
        public String toString() {
            return "LoggedOutsideBills[date=" + date + "]";
        }
    }

    /**
     * Locks the debts of this occurrence's payments, with {@code alsoLock}, before the bill: for a
     * writer that may {@link #nameLoggedForOccurrence name} one after it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForOccurrence(UUID actorId, UUID occurrenceId, Collection<UUID> alsoLock) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Set<UUID> toLock = new HashSet<>(alsoLock);
        toLock.addAll(payments.findDebtIdsForOccurrence(householdId, occurrenceId));
        if (!toLock.isEmpty()) {
            locks.lockInOrder(householdId, toLock);
        }
    }

    /**
     * The occurrence's payment that names no transaction is now about {@code recorded}, the one the
     * occurrence's mark wrote, so that re-stating or deleting it takes the payment along (#113).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void nameLoggedForOccurrence(UUID actorId, UUID occurrenceId, UUID recorded) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        for (DebtPayment payment : payments.findUnnamedForOccurrence(householdId, occurrenceId)) {
            payment.loggedByLinking(recorded);
            payments.saveAndFlush(payment);
        }
    }

    /**
     * What a card payment did for a debt: the payment it logged, or why it logged none.
     *
     * @param paymentId the debt payment, or null
     * @param notUpdated why the debt refused the payment, or null: the card payment is recorded all
     *     the same, and the person is told the plan was not updated
     */
    public record CardPaymentOutcome(UUID paymentId, String notUpdated) {

        @Override
        public String toString() {
            return "CardPaymentOutcome[paymentId=" + paymentId + ", notUpdated=" + notUpdated + "]";
        }
    }

    /**
     * Logs the payment a card payment makes on a manually tracked debt linked to the card, in the
     * card payment's own database transaction (ADR-0058): the same split and the same
     * settle-or-reopen as {@link #log}, and linked to the transfer so that undoing it is the only
     * way to change it.
     *
     * <p><b>A refusal here must not undo the card payment</b>, so the refusals this method knows of
     * are answered, not thrown: an exception crossing a transactional proxy would mark the whole
     * transaction rollback-only. The debt is locked without the exception-throwing lock, the rules
     * are the ones {@link #log} applies and are caught where they are raised, and the answer is a
     * reason string. A database failure is not caught and does roll the card payment back. A debt
     * that is not a candidate (its balance comes from the card, it is archived, it is paid off, or
     * it is not this household's) is not a refusal and gets no payment and no reason.
     *
     * <p>Locks the debt after the card, as the card → debt → bill order requires.
     *
     * @param amount the card payment's amount, in the card's currency
     * @param paidFromAccountId the account the card was paid from
     * @return null when the debt is not a candidate
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CardPaymentOutcome logFromCardPayment(
            UUID actorId,
            UUID debtId,
            Money amount,
            LocalDate paidDate,
            UUID transferGroupId,
            UUID paidFromAccountId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        locks.lockInOrder(householdId, List.of(debtId));
        Debt debt = debts.findByIdAndHouseholdId(debtId, householdId).orElse(null);
        if (debt == null || debt.isBalanceFromAccount() || debt.isArchived() || debt.isPaidOff()) {
            return null;
        }
        if (!amount.currency().equals(debt.currency())) {
            return new CardPaymentOutcome(null, "currency-mismatch");
        }
        try {
            requireRoomForAPayment(payments, householdId, debt.id());
            LocalDate date = requireNotInTheFuture(paidDate, "paidDate");
            DebtPayment payment = draft(debt, date, amount, PaymentProvenance.USER_LOGGED).row();
            payment.loggedByCardPayment(transferGroupId);
            payment.paidFrom(paidFromAccountId);
            DebtPayment saved = save(payment);
            settleOrReopen(debt);
            log.info(
                    "debt payment logged by a card payment householdId={} debtId={} paymentId={}"
                            + " transferGroupId={} byUserId={}",
                    householdId,
                    debt.id(),
                    saved.id(),
                    transferGroupId,
                    actorId);
            return new CardPaymentOutcome(saved.id(), null);
        } catch (ConflictException refused) {
            return new CardPaymentOutcome(null, refused.errorCode().code());
        } catch (InvalidRequestException refused) {
            return new CardPaymentOutcome(null, "invalid-date");
        }
    }

    /**
     * Undo: removes the payment a card payment logged, if it logged one, and keeps the debt's
     * paid-off flag in step. Idempotent. Takes the debt's lock after the card's, which the caller
     * holds.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void undoCardPayment(UUID actorId, UUID transferGroupId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        UUID debtId =
                payments.findDebtIdLoggedByCardPayment(householdId, transferGroupId).orElse(null);
        if (debtId == null) {
            return;
        }
        locks.lockInOrder(householdId, List.of(debtId));
        payments.deleteLoggedByCardPayment(householdId, debtId, transferGroupId);
        debts.findByIdAndHouseholdId(debtId, householdId).ifPresent(this::settleOrReopen);
        log.info(
                "debt payment removed with its card payment householdId={} debtId={}"
                        + " transferGroupId={} byUserId={}",
                householdId,
                debtId,
                transferGroupId,
                actorId);
    }

    /**
     * What logging this payment would record, <b>without recording it</b>.
     *
     * <p>The log-a-payment sheet shows the split and the resulting balance before the household
     * commits (docs/features/debt-plan.md, Payment actions). The alternative was computing it in
     * the browser, which means a second implementation of {@code round(balance × apr ÷ 1200)} — the
     * one formula this whole feature turns on, in the one place it could drift from this one. A few
     * cents of disagreement there, compounded, is a payoff date a month out.
     *
     * <p><b>It cannot disagree with {@link #log}</b>, and that is by construction rather than by
     * testing: both build the row through {@link #draft}. {@code log} saves it; this reads four
     * figures off it and lets it go. {@code
     * DebtIT.the_preview_is_exactly_what_logging_then_records} also asserts the two agree, so that
     * a future edit routing one of them around {@code draft} fails rather than drifts.
     *
     * <p><b>Write access, although it writes nothing.</b> It is served as a {@code POST}, to keep
     * the amount out of URLs that every layer logs, and this repository treats a non-{@code GET} as
     * a write a {@code VIEWER} is refused. It exists only to serve the log-a-payment sheet, which a
     * {@code VIEWER} never sees, so least privilege costs nobody anything. The split is taken
     * against today's balance whatever date the payment will carry, exactly as {@code log} does (a
     * known gap, recorded in the feature doc). <b>Whether it carries a month's interest is decided
     * for {@code paidDate}'s month</b>, today's when none is given, by the same rule logging uses.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the debt is not this household's
     * @throws ConflictException {@code debt-paid-off}, as logging would be
     */
    @Transactional(readOnly = true)
    public PaymentPreview preview(UUID actorId, UUID debtId, String amountText) {
        return preview(actorId, debtId, amountText, null);
    }

    /**
     * The same, for a payment dated {@code paidDate} — today when null.
     *
     * @throws InvalidRequestException for a date in the future, as logging would be
     */
    @Transactional(readOnly = true)
    public PaymentPreview preview(
            UUID actorId, UUID debtId, String amountText, LocalDate paidDate) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Debt debt = require(debtId, membership.household().id());
        requireNotSettled(debt);

        Currency currency = debt.currency();
        Money amount = AmountText.parse(amountText, currency, AmountText.Sign.POSITIVE, "amount");
        LocalDate date =
                paidDate == null ? balances.today() : requireNotInTheFuture(paidDate, "paidDate");
        return previewOf(draft(debt, date, amount, PaymentProvenance.USER_LOGGED), currency);
    }

    /**
     * What a check-in payment of {@code amount} today would record, built by {@link #draft} and
     * discarded: the weekly check-in's debt choice, which every member reads. <b>Membership, not
     * write access</b>, unlike {@link #preview}: the amount is the server's own surplus, never a
     * figure a caller supplied, so a {@code VIEWER} reading the week learns nothing they could not
     * already read on the debt's page.
     *
     * <p>The split is the general one (ADR-0043): when the surplus would be the month's first
     * payment it carries the month's interest, and the preview says so, so the plan's projection
     * after it can leave that month's interest out rather than charge it a second time.
     */
    @Transactional(readOnly = true)
    public PaymentPreview previewCheckInPayment(UUID actorId, UUID debtId, Money amount) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Debt debt = require(debtId, membership.household().id());
        return previewOf(
                draft(debt, balances.today(), amount, PaymentProvenance.CHECK_IN), debt.currency());
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * The row logging {@code amount} against this debt would write — built, never saved — and why
     * it carries the interest it does.
     *
     * <p>The single place a payment's split is decided, for every writer: {@link #log} (by hand,
     * and the check-in's bill prompt), {@link #logFromCheckIn}, and both previews. {@link
     * MonthInterest#decide} takes the decision from the debt's stored payments in {@code
     * paidDate}'s month, so the figure a household is shown before it commits is the figure it gets
     * after. A writer holds the debt's row lock before calling this.
     */
    private Drafted draft(
            Debt debt, LocalDate paidDate, Money amount, PaymentProvenance provenance) {
        DebtFacts facts = balances.factsFor(debt);
        Money balanceBefore = facts.balance();
        MonthInterest.Decision decision =
                MonthInterest.decide(
                        debt.id(),
                        paidDate,
                        balanceBefore,
                        // The rate of the month the payment is dated in (ADR-0056).
                        facts.monthly().aprIn(YearMonth.from(paidDate)),
                        rowsIn(debt.householdId(), debt.id(), YearMonth.from(paidDate)),
                        null,
                        balances.solver());
        return new Drafted(
                DebtPayment.of(
                        debt, paidDate, amount, decision.interest(), balanceBefore, provenance),
                decision);
    }

    /**
     * Refuses a {@code recordTransaction} that has nothing to record it against, or that would
     * count the movement twice.
     */
    private static void requireRecordable(NewDebtPayment requested) {
        if (requested.paidFromAccountId() == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "recording the payment needs the account it was paid from",
                    Map.of("field", "paidFromAccountId", "reason", "needs-paid-from"));
        }
        if (requested.transactionId() != null || requested.billOccurrenceId() != null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a payment that names its transaction or its bill records nothing more",
                    Map.of("field", "recordTransaction", "reason", "one-or-the-other"));
        }
    }

    /**
     * Writes the money-out transaction for a payment, in the account it names, paid to the debt by
     * name and filed under the category of the bill that pays the debt, when it has one (a debt has
     * no category of its own). The account is re-read through the household under its row lock.
     * Links it and flags it as the payment's own.
     */
    /** Whether a payment answers this bill occurrence, however it was logged. */
    @Transactional(readOnly = true)
    public boolean answersOccurrence(UUID householdId, UUID occurrenceId) {
        return payments.existsForOccurrence(householdId, occurrenceId);
    }

    /**
     * The payment already logged when this request is a repeat of one that succeeded: on this debt,
     * holding the token's row, with the same amount, account, note and links. Null when not.
     */
    private DebtPaymentView alreadyLogged(
            Household household, UUID debtId, NewDebtPayment requested) {
        if (requested.transactionId() != null
                || Boolean.TRUE.equals(requested.recordTransaction())
                || requested.paidFromAccountId() == null) {
            return null;
        }
        Account account = links.lockAccount(requested.paidFromAccountId(), household.id());
        Transaction row =
                bankRows.lockNamed(household.id(), List.of(requested.bankMatchToken())).getFirst();
        Debt debt = debts.findByIdAndHouseholdId(debtId, household.id()).orElse(null);
        DebtPayment payment =
                payments.findByHouseholdIdAndDebtIdAndTransactionId(
                                household.id(), debtId, row.id())
                        .orElse(null);
        if (debt == null || payment == null || payment.recordedTransaction()) {
            return null;
        }
        BigDecimal amount =
                AmountText.parse(
                                requested.amount(),
                                account.currency(),
                                AmountText.Sign.POSITIVE,
                                "amount")
                        .amount();
        if (payment.amount().compareTo(amount) != 0
                || !payment.paidFromAccountId().equals(Optional.of(account.id()))
                || !BankRows.sameNote(payment.note().orElse(null), requested.note())
                || !Objects.equals(
                        payment.plannedExtraId().orElse(null), requested.plannedExtraId())
                || !Objects.equals(
                        payment.billOccurrenceId().orElse(null), requested.billOccurrenceId())
                || !samePart(household, debt, payment, requested)) {
            return null;
        }
        return view(payment, debt.currency(), sourceNames(household.id(), List.of(payment)));
    }

    /** Whether the planned extra part stored is the one this request would have stored. */
    private boolean samePart(
            Household household, Debt debt, DebtPayment payment, NewDebtPayment requested) {
        if (requested.plannedExtraId() == null) {
            return requested.plannedExtraPart() == null;
        }
        DebtPlannedExtra extra = locks.lockPlannedExtra(requested.plannedExtraId(), household.id());
        Currency currency = debt.currency();
        Money wanted =
                requireLinkable(
                        household,
                        debt,
                        extra,
                        Money.of(payment.amount(), currency),
                        payment.paidDate(),
                        requested.plannedExtraPart(),
                        Money.of(
                                othersLinkedTo(extra.id(), household.id(), payment.id()),
                                currency));
        return payment.plannedExtraPart()
                .filter(part -> part.compareTo(wanted.amount()) == 0)
                .isPresent();
    }

    /**
     * The bank row a payment uses instead of recording one (rule 30), claimed after the account
     * lock and before the debt's.
     */
    private Transaction claimBankRow(Household household, NewDebtPayment requested) {
        if (requested.transactionId() != null
                || Boolean.TRUE.equals(requested.recordTransaction())
                || requested.paidFromAccountId() == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a bank row is used with the account it is in, instead of recording or linking",
                    Map.of("field", "bankMatchToken", "reason", "one-or-the-other"));
        }
        Account account = links.lockAccount(requested.paidFromAccountId(), household.id());
        BigDecimal amount =
                AmountText.parse(
                                requested.amount(),
                                account.currency(),
                                AmountText.Sign.POSITIVE,
                                "amount")
                        .amount();
        return bankRows.claimOne(
                household.id(),
                requested.bankMatchToken(),
                account.id(),
                amount.negate(),
                requested.paidDate());
    }

    private void recordSpending(Household household, Debt debt, DebtPayment payment) {
        if (heldAtACard(household.id(), debt)) {
            // The money went into the card (#176, G3): a money-out row here would leave the card
            // owing the same and take the payment out of net worth. Log a payment goes through Pay
            // a card ({@code CardHeldDebtPayments}); every other way here is refused.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this debt is paid by paying the card",
                    Map.of("field", "paidFromAccountId", "reason", "pay-the-card"));
        }
        UUID transactionId =
                transactions
                        .recordSpendingLocked(
                                household,
                                new PlannedSpending(
                                        payment.paidFromAccountId().orElseThrow(),
                                        payment.paidDate(),
                                        Money.of(payment.amount(), debt.currency()),
                                        payees.getOrCreate(household, debt.name()).id(),
                                        links.categoryOf(debt)),
                                "paidFromAccountId")
                        .id();
        payment.recordedWith(transactionId);
    }

    /** Whether a manually tracked debt is held at a card, whose payments are card payments. */
    private boolean heldAtACard(UUID householdId, Debt debt) {
        return !debt.isBalanceFromAccount()
                && debt.accountId()
                        .map(held -> links.cardsAmong(householdId, List.of(held)).containsKey(held))
                        .orElse(false);
    }

    /** Whether the payment still owns the transaction it recorded: not half of a transfer. */
    private boolean ownsTransaction(UUID householdId, DebtPayment payment) {
        return payment.recordedTransaction()
                && !transactions.isTransferHalf(householdId, payment.transactionId().orElseThrow());
    }

    /**
     * A recorded payment's link and account are not edited from the payment: the spending is in the
     * account it names, and re-pointing either would leave it there, or unlink a row the payment
     * would still delete.
     */
    private static void requireRecordedLinkUntouched(DebtPayment payment, PaymentChanges changes) {
        if (!payment.recordedTransaction()) {
            return;
        }
        boolean linkTouched = !(changes.transactionId() instanceof Change.Unchanged<UUID>);
        boolean accountTouched =
                switch (changes.paidFromAccountId()) {
                    case Change.Unchanged<UUID> ignored -> false;
                    case Change.Cleared<UUID> ignored -> true;
                    case Change.SetTo<UUID> to ->
                            !to.value().equals(payment.paidFromAccountId().orElse(null));
                };
        if (linkTouched || accountTouched) {
            throw new ConflictException(
                    ErrorCode.DEBT_PAYMENT_TRANSACTION_LINKED,
                    "this payment recorded its transaction; delete the payment to change it");
        }
    }

    /** The row a correction re-points the payment at, checked, its version moved (#170). */
    private Transaction linkedRow(UUID transactionId, Household household, Currency currency) {
        Transaction row = links.requireSpendingRow(transactionId, household.id(), currency);
        row.touch();
        return row;
    }

    /** Refuses a payment bigger than the money-out row it names as its money (#170). */
    private static void requireCoveredBy(Transaction row, Money amount) {
        if (amount.amount().compareTo(row.amount().negate()) > 0) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a payment cannot be more than the transaction it names",
                    Map.of("field", "amount", "reason", "more-than-the-row"));
        }
    }

    /** A drafted row and the interest decision it was built from. */
    private record Drafted(DebtPayment row, MonthInterest.Decision decision) {}

    private static PaymentPreview previewOf(Drafted drafted, Currency currency) {
        DebtPayment unsaved = drafted.row();
        return new PaymentPreview(
                Money.of(unsaved.interest(), currency),
                Money.of(unsaved.principal(), currency),
                Money.of(unsaved.balanceBefore(), currency),
                Money.of(unsaved.balanceAfter(), currency),
                drafted.decision().charge(),
                drafted.decision().month());
    }

    private List<MonthInterestRow> rowsIn(UUID householdId, UUID debtId, YearMonth month) {
        return payments.monthInterestRows(
                householdId, debtId, month.atDay(1), month.atEndOfMonth());
    }

    /**
     * Keeps {@code paid_off_at} in step with the balance the payments now imply.
     *
     * <p>Run after every payment write, including a delete: a debt is settled when its derived
     * balance reaches zero and reopened when a correction puts a balance back on it. Storing the
     * flag rather than deriving it is deliberate — it is what the ladder and the "writes are
     * refused" rule read, and it records <em>when</em> the household got there.
     */
    private void settleOrReopen(Debt debt) {
        DebtFacts facts = balances.factsFor(debt);
        Money balance = facts.balance();
        boolean settled = debt.isPaidOff();
        if (!balance.isPositive() && !settled) {
            // A debt the estimate cleared left the ladder on that day, not now (ADR-0046).
            debt.settle(facts.clearedAt().orElseGet(balances::now));
            debts.saveAndFlush(debt);
        } else if (balance.isPositive() && settled) {
            debt.reopen();
            debts.saveAndFlush(debt);
        }
    }

    /**
     * Resolves the transaction a payment points at, and refuses one that already settles another.
     *
     * <p>Resolved through the household first — the same path a plain transaction read uses, and
     * never taken on trust because the debt happens to reference the account. The uniqueness
     * look-up is the readable answer; {@code ux_debt_payments_transaction_id} is the control.
     */
    private UUID link(UUID transactionId, UUID householdId, UUID paymentId) {
        UUID resolved = links.requireTransaction(transactionId, householdId);
        if (recordedBySomeone(householdId, resolved)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_DEBT_PAYMENT,
                    "a debt payment recorded this transaction");
        }
        UUID except = paymentId == null ? new UUID(0L, 0L) : paymentId;
        if (payments.countOtherPaymentsSettledBy(householdId, resolved, except) > 0) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this transaction already settles a debt payment");
        }
        return resolved;
    }

    private boolean recordedBySomeone(UUID householdId, UUID transactionId) {
        return payments.existsRecordedBy(householdId, transactionId);
    }

    /**
     * Refuses a write that would take a debt past {@link DebtService#MAXIMUM_PAYMENTS_PER_DEBT}.
     *
     * <p><b>Static, and shared, because there is more than one writer.</b> The cap lived inside
     * {@link #log} alone while {@code DebtService.confirmBalance} also inserts a {@code
     * DebtPayment} — a {@code STATEMENT_CORRECTION} — so a caller with write access could walk
     * figures through {@code POST /api/debts/&#123;id&#125;/balance} and add a row per request
     * forever, past the cap and past the point logging a payment is refused. The constant's own
     * javadoc asserted that could not happen.
     *
     * <p>It is worse than disk: {@code DebtBalanceService.factsFor} aggregates over every payment
     * in the household on <em>every</em> debt read, so an unbounded history is an unbounded read
     * cost on every screen.
     *
     * <p>Here rather than in each writer so the next code path that inserts a payment cannot
     * quietly omit it.
     */
    static void requireRoomForAPayment(
            DebtPaymentRepository payments, UUID householdId, UUID debtId) {
        // A bank's corrections are left out: a daily-interest loan would otherwise fill the cap
        // and stop the household logging a payment (rule 32b).
        if (payments.countByHouseholdIdAndDebtIdAndFromBankFalse(householdId, debtId)
                >= DebtService.MAXIMUM_PAYMENTS_PER_DEBT) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this debt already has the most payments we allow");
        }
    }

    private DebtPaymentView view(DebtPayment payment, Currency currency) {
        return view(payment, currency, sourceNames(payment.householdId(), List.of(payment)));
    }

    private static DebtPaymentView view(
            DebtPayment payment, Currency currency, Map<UUID, String> sourceNames) {
        DebtPaymentView.FromCard fromCard =
                payment.cardPaymentTransferGroupId()
                        .map(
                                group ->
                                        new DebtPaymentView.FromCard(
                                                group,
                                                payment.paidFromAccountId()
                                                        .map(sourceNames::get)
                                                        .orElse(null)))
                        .orElse(null);
        return new DebtPaymentView(
                payment.id(),
                payment.debtId(),
                payment.paidDate(),
                Money.of(payment.amount(), currency),
                Money.of(payment.interest(), currency),
                Money.of(payment.principal(), currency),
                Money.of(payment.balanceAfter(), currency),
                payment.provenance().name(),
                payment.transactionId().orElse(null),
                payment.billOccurrenceId().orElse(null),
                payment.paidFromAccountId().orElse(null),
                payment.note().orElse(null),
                payment.plannedExtraId().orElse(null),
                payment.plannedExtraPart().map(part -> Money.of(part, currency)).orElse(null),
                payment.version(),
                fromCard,
                payment.recordedTransaction());
    }

    /** The names of the accounts card payments paid from, for the payments they logged. */
    private Map<UUID, String> sourceNames(UUID householdId, Collection<DebtPayment> rows) {
        List<UUID> ids = new ArrayList<>();
        for (DebtPayment row : rows) {
            if (row.cardPaymentTransferGroupId().isPresent()
                    && row.paidFromAccountId().isPresent()) {
                ids.add(row.paidFromAccountId().get());
            }
        }
        return links.accountNames(householdId, ids);
    }

    /** Such a payment is the card payment's, and is undone with it (ADR-0058). */
    /**
     * A bank's correction keeps its day and figure (rule 32b): moving it would free that day for
     * another uncapped row. Its note may change, and it may be deleted.
     */
    private static void requireOnlyANoteOnABankCorrection(
            DebtPayment payment, PaymentChanges changes) {
        if (payment.fromBank()
                && (changes.paidDate() != null
                        || changes.amount() != null
                        || !(changes.transactionId() instanceof Change.Unchanged<UUID>)
                        || !(changes.paidFromAccountId() instanceof Change.Unchanged<UUID>)
                        || !(changes.plannedExtraId() instanceof Change.Unchanged<UUID>)
                        || !(changes.plannedExtraPart() instanceof Change.Unchanged<String>))) {
            throw new ConflictException(
                    ErrorCode.CONFLICT,
                    "this correction came from the bank; only its note can change");
        }
    }

    private static void requireNotFromACardPayment(DebtPayment payment) {
        if (payment.cardPaymentTransferGroupId().isPresent()) {
            throw new ConflictException(
                    ErrorCode.DEBT_PAYMENT_FROM_CARD,
                    "this payment was logged by a card payment; undo that payment instead");
        }
    }

    private static Pageable pageable(int page, int size) {
        return PageResponse.request(page, size);
    }

    private Debt require(UUID debtId, UUID householdId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }

    /** Resolved through the household, locked until the transaction ends and read fresh. */
    private Debt lock(UUID debtId, UUID householdId) {
        return locks.lock(debtId, householdId);
    }

    private DebtPayment requirePayment(UUID householdId, UUID debtId, UUID paymentId) {
        return payments.findOne(householdId, debtId, paymentId)
                .orElseThrow(() -> new NotFoundException("no such payment"));
    }

    /**
     * {@link #requirePayment} under the debt's lock for a payment this transaction read before it,
     * to learn which rows to lock first ({@link #lockHeldRowsFor}, a correction's): read again as
     * committed ({@link DebtLocks#readAgain}). Otherwise a delete racing an edit of the same
     * payment would delete the instance read before the edit, fail its version check, and answer
     * {@code 409 stale-version} for a payment it could delete, and a correction would not see that
     * the payment was re-pointed meanwhile. One that is gone is a 404, as before.
     */
    private DebtPayment requirePaymentReadBefore(UUID householdId, UUID debtId, UUID paymentId) {
        return locks.readAgain(requirePayment(householdId, debtId, paymentId));
    }

    /**
     * A payment's date: see {@link DebtDates}. Not before 1900, and not after today anywhere on
     * Earth, so a household east of UTC can date a payment with its own today, and the month whose
     * interest it carries is the household's month.
     */
    private LocalDate requireNotInTheFuture(LocalDate date, String field) {
        return DebtDates.requirePlausible(date, field, balances.now());
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the payment changed since it was read");
        }
    }

    /**
     * A settled debt takes no new payment, and a card in the plan takes none here at all: its
     * payments are transfers into the card, and a debt payment row beside one would be a second
     * record of it.
     */
    private static void requireNotSettled(Debt debt) {
        if (debt.isBalanceFromAccount()) {
            throw DebtService.fromItsCard();
        }
        if (debt.isPaidOff()) {
            throw new ConflictException(
                    ErrorCode.DEBT_PAID_OFF,
                    "this debt is paid off; confirm a balance to reopen it");
        }
    }

    /**
     * Saves and flushes, turning the two uniqueness indexes into answers a person can read.
     *
     * <p>The look-up in {@link #link} is the good path; these are the controls. Two members
     * attaching the same charge at the same moment both find nothing — and one of them still has to
     * be told, and told that it is already recorded rather than that something broke.
     */
    private DebtPayment save(DebtPayment payment) {
        try {
            return payments.saveAndFlush(payment);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_debt_payments_transaction_id")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this transaction already settles a debt payment");
            }
            if (mentions(violation, "ux_debt_payments_bill_occurrence_id")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this bill occurrence already has a payment");
            }
            throw violation;
        }
    }

    /**
     * The planned extra a corrected payment ends up fulfilling, or null for none: its own when the
     * request does not mention the link, the one it names, or none when it clears the link or its
     * part (a part with no row, and a row with no part, are not a link).
     */
    private static UUID linkAfter(PaymentChanges changes, DebtPayment payment) {
        UUID current = payment.plannedExtraId().orElse(null);
        UUID wanted =
                switch (changes.plannedExtraId()) {
                    case Change.Unchanged<UUID> ignored -> current;
                    case Change.Cleared<UUID> ignored -> null;
                    case Change.SetTo<UUID> set -> set.value();
                };
        if (changes.plannedExtraPart() instanceof Change.SetTo<String> && wanted == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a planned extra part needs the planned extra it counts toward",
                    Map.of("field", "plannedExtraId"));
        }
        if (changes.plannedExtraPart() instanceof Change.Cleared<String>
                && changes.plannedExtraId() instanceof Change.Unchanged<UUID>) {
            return null;
        }
        return wanted;
    }

    /**
     * The part to link: the one the request names; else the payment's own, while it still fulfils
     * the same row; else null, which {@link #requireLinkable} reads as what is left of the row.
     */
    private static String partAfter(PaymentChanges changes, DebtPayment payment, UUID linkedTo) {
        if (changes.plannedExtraPart() instanceof Change.SetTo<String> set) {
            return set.value();
        }
        boolean sameRow =
                linkedTo != null && linkedTo.equals(payment.plannedExtraId().orElse(null));
        if (sameRow && !(changes.plannedExtraPart() instanceof Change.Cleared<String>)) {
            return payment.plannedExtraPart().map(BigDecimal::toPlainString).orElse(null);
        }
        return null;
    }

    /**
     * The part of a payment that fulfils {@code extra}, or the refusal (ADR-0057).
     *
     * <p>Refused with {@code 422 planned-extra-link-invalid} when the payment's month is not the
     * row's, when the row names a different debt, when a Let-the-plan-decide row (base currency)
     * meets a debt in another currency, when the part is more than the payment, and when the parts
     * linked to the row would sum above its amount. Called with the row locked, so the sum is
     * checked while nobody can add to it.
     *
     * @param part the part as the caller wrote it; null for what is left of the row, capped at the
     *     payment
     * @param others what the row's other payments already carry, read while the row is locked
     */
    private Money requireLinkable(
            Household household,
            Debt debt,
            DebtPlannedExtra extra,
            Money amount,
            LocalDate paidDate,
            String part,
            Money others) {
        return PlannedExtraLinkRules.requireLinkable(
                household, debt, extra, amount, paidDate, part, others);
    }

    /**
     * What the other payments linked to a planned extra carry, the card payments counted toward it
     * included (#172); call with the row locked.
     */
    private BigDecimal othersLinkedTo(UUID plannedExtraId, UUID householdId, UUID exceptPaymentId) {
        BigDecimal paid =
                payments.plannedExtraPaidExcept(householdId, plannedExtraId, exceptPaymentId);
        BigDecimal cards =
                cardPayments.plannedExtraPaidExcept(householdId, plannedExtraId, new UUID(0L, 0L));
        return (paid == null ? BigDecimal.ZERO : paid).add(cards == null ? BigDecimal.ZERO : cards);
    }

    /** See {@code BillService.mentions} — matched on our own constraint name, not on text. */
    private static boolean mentions(DataIntegrityViolationException violation, String constraint) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(constraint)) {
                return true;
            }
        }
        return false;
    }
}
