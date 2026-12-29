package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.HeldBillDate;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * <b>Which bill date a payment pays</b>: the one rule every check that a debt is paid down once
 * asks (#176, the phase-2 review's first follow-up). Calendar months leaked because the statement
 * matcher answers a due date in a window around the row, from ten days before it to five after
 * (StatementMatch): the lender's pull on 2 January pays the 1 January date, and a payment logged by
 * hand on 31 December may be that same payment. So a payment is keyed on the occurrence it pays,
 * never on its month.
 *
 * <ul>
 *   <li>A payment the bill logged (statement name, charge rule, Needs you, Bills, the check-in)
 *       names its occurrence ({@code bill_occurrence_id}).
 *   <li>A payment logged by hand on a debt that has a bill <b>claims</b> one: the {@code
 *       billDueDate} sent with it, or else the bill's date nearest the payment within <b>the
 *       matcher's own window</b> (the due date from {@value #BEFORE} days before the payment to
 *       {@value #AFTER} days after: paid up to ten days late or five early, exactly what {@link
 *       StatementMatch#inWindow} accepts of a bank row), the earlier of two as near. <b>Stable</b>:
 *       never moved by which dates other payments have reached (round 4 on ba28a2a2). The same
 *       window, not a mirror of it (the review of 84ae9df9, H1): a hand payment and a bank row on
 *       the same day must pay the same date, or one of them pays the loan down a second time.
 *       Derived on every read, never stored, so an existing install's payments claim at once and
 *       nothing is backfilled.
 *   <li>A payment counted toward a planned extra never claims a date: an extra is on top of the
 *       regular payment (follow-up 4). Nor does one the person called extra ("No, it's extra",
 *       {@code extra_payment}, V96), and neither may claim one.
 *   <li>A payment dated more than about two months ({@value #POSSIBLE_DAYS} days) before a date
 *       claims nothing and may claim nothing: it is a prepayment, on top.
 * </ul>
 *
 * <p>Household-scoped reads; no transaction of its own (it runs in its caller's).
 */
@Component
public class BillClaims {

    /**
     * How many days before a payment the date it pays may fall: paid up to ten days late. The
     * matcher's {@link StatementMatch#LATE_DAYS}, never a copy of it.
     */
    public static final int BEFORE = StatementMatch.LATE_DAYS;

    /**
     * How many days after a payment the date it pays may fall: paid up to five days early. The
     * matcher's {@link StatementMatch#EARLY_DAYS}, never a copy of it.
     */
    public static final int AFTER = StatementMatch.EARLY_DAYS;

    /** How far ahead a payment that claims nothing may still be the next date's: two months. */
    static final int POSSIBLE_DAYS = 62;

    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final DebtPaymentRepository payments;
    private final AccountRepository accounts;

    public BillClaims(
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments,
            AccountRepository accounts) {
        this.bills = bills;
        this.occurrences = occurrences;
        this.payments = payments;
        this.accounts = accounts;
    }

    /**
     * Whether a payment of its bill pays this debt down by itself, before asking whether a payment
     * logged by hand already did (#176, AG2; {@code PlanLinkDebts.paidAutomatically} adds that): a
     * debt in the plan in the base currency, an installment debt kept by hand, so neither a card in
     * the plan (paid by card payments) nor a manual debt held at a card.
     */
    public boolean paysDownByItself(UUID householdId, Debt debt, Currency base) {
        return !debt.isPaidOff()
                && !debt.isArchived()
                && debt.currency().equals(base)
                && debt.kind() == DebtKind.INSTALLMENT
                && !debt.isBalanceFromAccount()
                && !heldAtACard(householdId, debt);
    }

    /** A manually tracked debt held at a card: its payments are the card's (#176, G3). */
    public boolean heldAtACard(UUID householdId, Debt debt) {
        return debt.accountId()
                .flatMap(held -> accounts.findByIdAndHouseholdId(held, householdId))
                .filter(Account::isCard)
                .isPresent();
    }

    /**
     * Whether a payment logged by hand claims this bill date, or may (the possible tier): an
     * automatic mark on it then holds the pay-down back, and logs nothing (follow-ups 1 and 3).
     */
    public boolean heldForAHandPayment(UUID householdId, Debt debt, LocalDate dueDate) {
        return handPaymentFor(householdId, debt, dueDate).isPresent()
                || possibleHandPaymentFor(householdId, debt, dueDate).isPresent();
    }

    /**
     * The debt's bill dates an automatic mark held the pay-down back on (V95) that still have no
     * payment: what Needs you asks about and deleting the hand payment records. Newest first.
     */
    public List<BillOccurrence> heldDates(UUID householdId, Debt debt) {
        return debt.billId()
                .map(billId -> occurrences.findDebtPaymentHeld(householdId, billId))
                .orElse(List.of());
    }

    /**
     * {@link #heldDates}, the date and the row only, as the database holds them now: for a check
     * made under the debt's lock that must see a mark committed since this transaction first read
     * the dates (N4).
     */
    public List<HeldBillDate> heldRowsNow(UUID householdId, Debt debt) {
        return debt.billId()
                .map(billId -> occurrences.findDebtPaymentHeldRows(householdId, billId))
                .orElse(List.of());
    }

    /**
     * The bill date a payment logged by hand pays, or empty: the debt has no bill, the payment
     * counts toward a planned extra, or no date of the bill falls in the window.
     *
     * @param explicit the {@code billDueDate} the person chose, or null
     */
    public Optional<LocalDate> claimedDue(
            UUID householdId,
            Debt debt,
            LocalDate paidDate,
            LocalDate explicit,
            boolean towardAPlannedExtra) {
        if (towardAPlannedExtra || debt.billId().isEmpty() || paidDate == null) {
            return Optional.empty();
        }
        if (explicit != null) {
            return Optional.of(explicit);
        }
        Bill bill = bills.findByIdAndHouseholdId(debt.billId().get(), householdId).orElse(null);
        if (bill == null) {
            return Optional.empty();
        }
        List<LocalDate> dates =
                datesBetween(bill, paidDate.minusDays(BEFORE), paidDate.plusDays(AFTER));
        if (dates.isEmpty()) {
            return Optional.empty();
        }
        // Stable (round 4 on ba28a2a2): from the payment's own date and the bill's dates alone,
        // never from which dates other payments have reached since. A claim that moved to "a date
        // nothing has paid yet" moved under a link deciding whether this payment was already on
        // the loan.
        return dates.stream().min(nearest(paidDate));
    }

    /**
     * The bill date a <b>bank row</b> claims (ADR-0086, decision 10, the review of 6645e877): the
     * bill's date nearest the row in the matcher's window, earlier of two as near, <b>never one
     * held by a different row</b> (its occurrence already holds another transaction). A row stands
     * for exactly one real payment, so a date another row already paid is that row's, never this
     * one's, whatever the payments on it name.
     *
     * @param rowId the row, or null for one not saved yet (then any held date is another row's)
     */
    public Optional<LocalDate> claimedDueForRow(
            UUID householdId, Debt debt, LocalDate rowDate, UUID rowId) {
        return windowDates(householdId, debt, rowDate)
                .filter(date -> !heldByAnotherRow(householdId, debt.billId().get(), date, rowId))
                .min(nearest(rowDate));
    }

    /**
     * The bill's date nearest {@code rowDate} in the matcher's window, the earlier of two as near,
     * whoever holds it: what a row's own date would claim before the dates other rows hold are set
     * aside.
     */
    public Optional<LocalDate> nearestBillDate(UUID householdId, Debt debt, LocalDate rowDate) {
        return windowDates(householdId, debt, rowDate).min(nearest(rowDate));
    }

    private Stream<LocalDate> windowDates(UUID householdId, Debt debt, LocalDate rowDate) {
        if (debt.billId().isEmpty() || rowDate == null) {
            return Stream.empty();
        }
        return bills.findByIdAndHouseholdId(debt.billId().get(), householdId)
                .map(
                        bill ->
                                datesBetween(
                                        bill, rowDate.minusDays(BEFORE), rowDate.plusDays(AFTER))
                                        .stream())
                .orElseGet(Stream::empty);
    }

    private static Comparator<LocalDate> nearest(LocalDate from) {
        return Comparator.comparingLong(
                        (LocalDate date) -> Math.abs(ChronoUnit.DAYS.between(from, date)))
                .thenComparing(Comparator.naturalOrder());
    }

    /** Whether this date's occurrence holds a transaction that is not {@code rowId}. */
    private boolean heldByAnotherRow(UUID householdId, UUID billId, LocalDate date, UUID rowId) {
        return occurrences
                .findOne(householdId, billId, date)
                .flatMap(BillOccurrence::transactionId)
                .filter(held -> !held.equals(rowId))
                .isPresent();
    }

    /**
     * {@link #claimedDue} of a payment already saved: its occurrence's date, the date the person
     * said it pays ({@code claimed_due_date}, V94), or the window rule.
     */
    public Optional<LocalDate> claimedDue(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()) {
            return payment.billOccurrenceId()
                    .flatMap(id -> occurrences.findByIdAndHouseholdId(id, householdId))
                    .map(BillOccurrence::dueDate);
        }
        if (payment.plannedExtraId().isPresent() || payment.isExtraPayment()) {
            return Optional.empty();
        }
        return claimedDue(
                householdId,
                debt,
                payment.paidDate(),
                payment.claimedDueDate().orElse(null),
                false);
    }

    /**
     * The bill date a payment logged by hand <b>may</b> pay (the possible-claim tier): it claims
     * none, counts toward no planned extra, and is dated after the bill's previous date and before
     * this one's window, as a payment made on the 3rd for the 19th is. Never decided alone: an
     * automatic mark on that date asks, Mark paid says so with the box unticked, and M1 asks.
     */
    public Optional<LocalDate> possibleDue(
            UUID householdId, Debt debt, LocalDate paidDate, LocalDate explicit, boolean extra) {
        if (extra
                || explicit != null
                || debt.billId().isEmpty()
                || paidDate == null
                || claimedDue(householdId, debt, paidDate, null, false).isPresent()) {
            return Optional.empty();
        }
        Bill bill = bills.findByIdAndHouseholdId(debt.billId().get(), householdId).orElse(null);
        if (bill == null) {
            return Optional.empty();
        }
        // The first date after the payment's window; the previous date is before the payment,
        // since nothing falls in the window around it.
        return datesBetween(bill, paidDate.plusDays(AFTER + 1L), paidDate.plusDays(POSSIBLE_DAYS))
                .stream()
                .findFirst();
    }

    /** {@link #possibleDue} of a payment already saved. */
    public Optional<LocalDate> possibleDue(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()
                || payment.claimedDueDate().isPresent()
                || payment.isExtraPayment()) {
            return Optional.empty();
        }
        return possibleDue(
                householdId, debt, payment.paidDate(), null, payment.plannedExtraId().isPresent());
    }

    /**
     * Whether {@code date} is one of the bill's dates a payment on {@code paidDate} may pay: one in
     * the payment's own month, which is what the preview offers ({@code billDatesDue}; a weekly
     * bill's first Monday included, the review of 84ae9df9, M1), or one from the claim window's
     * start to two months after the payment (the possible tier, and the next month's date a payment
     * late in the month claims).
     */
    public boolean isBillDate(UUID householdId, Debt debt, LocalDate paidDate, LocalDate date) {
        if (debt.billId().isEmpty() || paidDate == null || date == null) {
            return false;
        }
        return bills.findByIdAndHouseholdId(debt.billId().get(), householdId)
                .map(
                        bill ->
                                bill.datesIn(YearMonth.from(paidDate)).contains(date)
                                        || datesBetween(
                                                        bill,
                                                        paidDate.minusDays(BEFORE),
                                                        paidDate.plusDays(POSSIBLE_DAYS))
                                                .contains(date))
                .orElse(false);
    }

    /** A payment logged by hand that may pay this bill date ({@link #possibleDue}). */
    public Optional<DebtPayment> possibleHandPaymentFor(
            UUID householdId, Debt debt, LocalDate dueDate) {
        if (debt.billId().isEmpty()) {
            return Optional.empty();
        }
        for (DebtPayment payment :
                payments.findLoggedOutsideBills(
                        householdId,
                        debt.id(),
                        dueDate.minusDays(POSSIBLE_DAYS),
                        dueDate.minusDays(AFTER + 1L))) {
            if (possibleDue(householdId, debt, payment).filter(dueDate::equals).isPresent()) {
                return Optional.of(payment);
            }
        }
        return Optional.empty();
    }

    /**
     * What Mark paid and Use a transaction say is already logged for this date: a payment that
     * claims it, else one that may (the box then starts unticked).
     */
    public Optional<DebtPayment> loggedFor(UUID householdId, Debt debt, LocalDate dueDate) {
        return handPaymentFor(householdId, debt, dueDate)
                .or(() -> possibleHandPaymentFor(householdId, debt, dueDate));
    }

    /**
     * A payment logged by hand, answering no bill and toward no planned extra, that claims this
     * bill date: what the automatic pay-down and the "already logged" note ask (follow-ups 1 and
     * 3). Newest first.
     */
    public Optional<DebtPayment> handPaymentFor(UUID householdId, Debt debt, LocalDate dueDate) {
        if (debt.billId().isEmpty()) {
            return Optional.empty();
        }
        for (DebtPayment payment :
                payments.findLoggedOutsideBills(
                        householdId,
                        debt.id(),
                        // Wide enough for a date the person chose (V94), up to the end of its
                        // month (isBillDate); the claim decides.
                        dueDate.minusDays(POSSIBLE_DAYS),
                        latestOf(
                                dueDate.plusDays(BEFORE),
                                YearMonth.from(dueDate).atEndOfMonth()))) {
            if (claimedDue(householdId, debt, payment).filter(dueDate::equals).isPresent()) {
                return Optional.of(payment);
            }
        }
        return Optional.empty();
    }

    /**
     * The payment the debt's bill logged for this date (by the bank, a charge rule, Needs you,
     * Bills or the check-in): not one a person logged that marked the bill, nor a card payment's.
     * What M1 asks of the date a hand payment would claim.
     */
    public Optional<DebtPayment> billPaymentFor(UUID householdId, Debt debt, LocalDate dueDate) {
        return debt.billId()
                .flatMap(billId -> occurrences.findOne(householdId, billId, dueDate))
                .flatMap(
                        occurrence ->
                                payments
                                        .findLoggedByItsBillFor(
                                                householdId, debt.id(), occurrence.id())
                                        .stream()
                                        .findFirst());
    }

    private static LocalDate latestOf(LocalDate one, LocalDate other) {
        return one.isAfter(other) ? one : other;
    }

    /** The bill's dates from {@code from} to {@code to}, both included, in order. */
    static List<LocalDate> datesBetween(Bill bill, LocalDate from, LocalDate to) {
        List<LocalDate> found = new ArrayList<>();
        for (YearMonth month = YearMonth.from(from);
                !month.isAfter(YearMonth.from(to));
                month = month.plusMonths(1)) {
            for (LocalDate date : bill.datesIn(month)) {
                if (!date.isBefore(from) && !date.isAfter(to)) {
                    found.add(date);
                }
            }
        }
        return found;
    }
}
