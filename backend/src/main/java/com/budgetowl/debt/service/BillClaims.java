package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.HeldBillDate;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import java.math.BigDecimal;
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
 *   <li>A payment logged by hand on a debt that has a bill <b>claims</b> one, <b>decided once, as
 *       it is written, and stored</b> ({@code claimed_due_date}, {@code claim_decided}, V100;
 *       ADR-0086, decision 14): the {@code billDueDate} the person chose, or else the one bill date
 *       still <b>open</b> in the matcher's own window around it (the due date from {@value #BEFORE}
 *       days before the payment to {@value #AFTER} days after, exactly what {@link
 *       StatementMatch#inWindow} accepts of a bank row; open: not paid or skipped, and answered by
 *       no payment on the loan). Two open there, and the form asks which ({@link #openClaim});
 *       none, and it claims none. Nothing reads the claim again from the payment's date or from
 *       what other payments reached since: five review rounds of claims inferred on every read each
 *       found a new way for the inference to point at the wrong date.
 *   <li>A payment from before V100 has no decided claim. Unless the person chose its date, it
 *       answers no date and <b>may</b> pay any of the bill's dates in its window: asked about,
 *       never decided ({@link #mayPay}).
 *   <li>A payment counted toward a planned extra never claims a date: an extra is on top of the
 *       regular payment (follow-up 4). Nor does one the person called extra ("No, it's extra",
 *       {@code extra_payment}, V96), and neither may claim one.
 *   <li>A payment with no claim may pay the first bill date after its window, up to about two
 *       months ({@value #POSSIBLE_DAYS} days) on: the possible tier, asked about, never decided.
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
        return loggedFor(householdId, debt, dueDate).isPresent();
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
     * The bill's date nearest a payment about to be logged by hand, in the matcher's window, the
     * earlier of two as near, whoever paid it: <b>a question asked as it is written</b>, never a
     * claim. What the log form's "the bill already recorded this" check asks (decision 7), so a
     * payment typed beside the bank's own is caught before it is logged twice.
     *
     * @param explicit the {@code billDueDate} the person chose, or null
     */
    public Optional<LocalDate> nearestDue(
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
        return nearestBillDate(householdId, debt, paidDate);
    }

    /**
     * The first bill date after a payment's window, up to {@value #POSSIBLE_DAYS} days on, when no
     * bill date falls in the window, whoever paid it: with {@link #nearestDue}, what the log form's
     * "the bill already recorded this" check asks of a payment made on the 3rd that the bank
     * already paid on the 19th. A question asked as it is written, never a claim.
     */
    public Optional<LocalDate> nextDueAfterItsWindow(
            UUID householdId, Debt debt, LocalDate paidDate) {
        if (debt.billId().isEmpty() || paidDate == null) {
            return Optional.empty();
        }
        return bills.findByIdAndHouseholdId(debt.billId().get(), householdId)
                .filter(
                        bill ->
                                datesBetween(
                                                bill,
                                                paidDate.minusDays(BEFORE),
                                                paidDate.plusDays(AFTER))
                                        .isEmpty())
                .flatMap(
                        bill ->
                                datesBetween(
                                                bill,
                                                paidDate.plusDays(AFTER + 1L),
                                                paidDate.plusDays(POSSIBLE_DAYS))
                                        .stream()
                                        .findFirst());
    }

    /**
     * The bill dates in the matcher's window around a payment about to be logged by hand that the
     * <b>loan still owes</b>, nearest first, the earlier of two as near (V100, ADR-0086 decision
     * 14): not skipped, and answered by no payment on the loan, whether still due or already paid
     * by a row or a tick that left the loan as it was (a catch-up payment typed for it is that
     * date's). One is the date the payment claims; two or more and the form asks "Which bill date
     * is this for?"; none and it claims none.
     */
    public OpenClaim openClaim(UUID householdId, Debt debt, LocalDate paidDate) {
        if (debt.billId().isEmpty() || paidDate == null) {
            return new OpenClaim(List.of());
        }
        UUID billId = debt.billId().get();
        List<LocalDate> owed =
                windowDates(householdId, debt, paidDate)
                        .filter(date -> isOwed(householdId, debt, billId, date))
                        .toList();
        if (owed.size() == 1 && isMarkedPaid(householdId, billId, owed.get(0))) {
            // The one date owed near it already shows paid (round 7): the person may have left
            // the loan as it was on purpose, and this be the next installment paid early. Never
            // decided alone: the next owed date is offered beside it, and with no answer the
            // payment stays undecided, so every link it may be asks.
            Optional<LocalDate> next = nextOwedAfterItsWindow(householdId, debt, paidDate);
            if (next.isPresent()) {
                owed = List.of(owed.get(0), next.get());
            }
        }
        return new OpenClaim(owed.stream().sorted(nearest(paidDate)).toList());
    }

    private boolean isMarkedPaid(UUID householdId, UUID billId, LocalDate date) {
        return occurrences
                .findOne(householdId, billId, date)
                .filter(occurrence -> occurrence.status() == OccurrenceStatus.PAID)
                .isPresent();
    }

    /** The first bill date after a payment's window, up to two months on, the loan still owes. */
    private Optional<LocalDate> nextOwedAfterItsWindow(
            UUID householdId, Debt debt, LocalDate paidDate) {
        UUID billId = debt.billId().get();
        return bills.findByIdAndHouseholdId(billId, householdId)
                .flatMap(
                        bill ->
                                datesBetween(
                                                bill,
                                                paidDate.plusDays(AFTER + 1L),
                                                paidDate.plusDays(POSSIBLE_DAYS))
                                        .stream()
                                        .filter(date -> isOwed(householdId, debt, billId, date))
                                        .findFirst());
    }

    /**
     * The bill dates still open near a payment about to be logged, nearest first ({@link
     * #openClaim}).
     */
    public record OpenClaim(List<LocalDate> dates) {

        public OpenClaim {
            dates = List.copyOf(dates);
        }

        /** The date the payment claims: the only one owed near it. */
        public Optional<LocalDate> date() {
            return dates.size() == 1 ? Optional.of(dates.get(0)) : Optional.empty();
        }

        /** The dates the form asks between: two or more owed, none more plausible. */
        public List<LocalDate> choices() {
            return dates.size() > 1 ? dates : List.of();
        }
    }

    /**
     * Whether the loan still owes this bill date a payment, so one typed on it may claim it: not
     * skipped, and no payment on the loan answers it. A date paid by a row or a tick with no loan
     * payment is owed (round 6): the bill is paid, the loan is not, and a payment typed later is
     * most likely that one (a bare tick, then the payment logged on the debt's page; or a late
     * installment typed after its row was linked with the debt left as it was).
     */
    private boolean isOwed(UUID householdId, Debt debt, UUID billId, LocalDate date) {
        Optional<BillOccurrence> occurrence = occurrences.findOne(householdId, billId, date);
        if (occurrence.isPresent()
                && (occurrence.get().status() == OccurrenceStatus.SKIPPED
                        || payments.existsForOccurrence(householdId, occurrence.get().id()))) {
            return false;
        }
        return payments.findClaiming(householdId, debt.id(), date).isEmpty();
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
     * The bill date a payment already saved answers: its occurrence's, or the one it claims, stored
     * as it was written or chosen by the person since (V94, V100). <b>Read, never derived</b>: a
     * payment with no stored claim answers no date (it may pay one, {@link #mayPay}).
     */
    public Optional<LocalDate> claimedDue(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()) {
            return payment.billOccurrenceId()
                    .flatMap(id -> occurrences.findByIdAndHouseholdId(id, householdId))
                    .map(BillOccurrence::dueDate);
        }
        if (payment.plannedExtraId().isPresent()
                || payment.isExtraPayment()
                || debt.billId().isEmpty()) {
            return Optional.empty();
        }
        return currentClaim(householdId, debt, payment);
    }

    /**
     * A payment's stored claim while it is still one of the bill's dates (round 6): a bill whose
     * day, frequency, start or end changed, or a debt linked to another bill, can leave a claim on
     * a date the bill no longer has. Such a claim is never rewritten; it reads as no claim, and the
     * payment as undecided, so a link it may be asks.
     */
    private Optional<LocalDate> currentClaim(UUID householdId, Debt debt, DebtPayment payment) {
        return payment.claimedDueDate().filter(claim -> isOneOfItsDates(householdId, debt, claim));
    }

    /** A stored claim on a date the bill no longer has ({@link #currentClaim}). */
    private boolean staleClaim(UUID householdId, Debt debt, DebtPayment payment) {
        return payment.claimedDueDate().isPresent()
                && currentClaim(householdId, debt, payment).isEmpty();
    }

    /**
     * The bill date a payment about to be logged by hand <b>may</b> pay (the possible-claim tier):
     * none of the bill's dates in its window is still open ({@link #openClaim}), and this is the
     * first open one after the window, up to {@value #POSSIBLE_DAYS} days on, as a payment made on
     * the 3rd for the 19th is, or a fortnightly installment paid a week early. The log form asks
     * "Is this the {date} payment?"; Yes stores it as the claim, No marks the payment extra.
     */
    public Optional<LocalDate> possibleDue(
            UUID householdId, Debt debt, LocalDate paidDate, LocalDate explicit, boolean extra) {
        if (extra
                || explicit != null
                || debt.billId().isEmpty()
                || paidDate == null
                || !openClaim(householdId, debt, paidDate).dates().isEmpty()) {
            return Optional.empty();
        }
        Bill bill = bills.findByIdAndHouseholdId(debt.billId().get(), householdId).orElse(null);
        if (bill == null) {
            return Optional.empty();
        }
        UUID billId = debt.billId().get();
        return datesBetween(bill, paidDate.plusDays(AFTER + 1L), paidDate.plusDays(POSSIBLE_DAYS))
                .stream()
                .filter(date -> isOwed(householdId, debt, billId, date))
                .findFirst();
    }

    /**
     * {@link #possibleDue} of a payment already saved that claims no date, from its own date and
     * the bill's dates alone: the first bill date after its window, whatever its window held. An
     * undecided one may also pay the dates in its window ({@link #undecidedDates}); since round 7
     * it may pay this one too, so a payment left undecided between a date shown paid and the next
     * one is asked about by every link (a payment from before V100 typed within two months of a
     * bill date may be asked about once).
     */
    public Optional<LocalDate> possibleDue(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()
                || currentClaim(householdId, debt, payment).isPresent()
                || payment.isExtraPayment()
                || payment.plannedExtraId().isPresent()
                || debt.billId().isEmpty()) {
            return Optional.empty();
        }
        Bill bill = bills.findByIdAndHouseholdId(debt.billId().get(), householdId).orElse(null);
        if (bill == null) {
            return Optional.empty();
        }
        LocalDate paidDate = payment.paidDate();
        return datesBetween(bill, paidDate.plusDays(AFTER + 1L), paidDate.plusDays(POSSIBLE_DAYS))
                .stream()
                .findFirst();
    }

    /**
     * The bill dates an <b>undecided</b> payment may pay: one from before V100 that claims no date,
     * dated so that the date is in its window. Asked about, never decided (decision 14).
     */
    public List<LocalDate> undecidedDates(UUID householdId, Debt debt, DebtPayment payment) {
        if (!undecided(householdId, debt, payment)) {
            return List.of();
        }
        return windowDates(householdId, debt, payment.paidDate()).toList();
    }

    /**
     * A payment logged by hand that <b>may</b> pay this bill date though it claims none: an
     * undecided one with the date in its window ({@link #undecidedDates}), else the possible tier
     * ({@link #possibleHandPaymentFor}). What every link asks about, never decides.
     */
    public Optional<DebtPayment> mayPay(UUID householdId, Debt debt, LocalDate dueDate) {
        return undecidedPaymentFor(householdId, debt, dueDate)
                .or(() -> possibleHandPaymentFor(householdId, debt, dueDate));
    }

    private Optional<DebtPayment> undecidedPaymentFor(
            UUID householdId, Debt debt, LocalDate dueDate) {
        if (debt.billId().isEmpty()) {
            return Optional.empty();
        }
        // Its window holds the date: paid from five days before it to ten after.
        return payments
                .findLoggedOutsideBills(
                        householdId, debt.id(), dueDate.minusDays(AFTER), dueDate.plusDays(BEFORE))
                .stream()
                .filter(payment -> undecided(householdId, debt, payment))
                .findFirst();
    }

    /**
     * A payment typed on the loan whose bill date is not decided: one from before V100 with no
     * claim, or one whose stored claim the bill no longer has ({@link #currentClaim}).
     */
    private boolean undecided(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()
                || payment.isExtraPayment()
                || payment.plannedExtraId().isPresent()) {
            return false;
        }
        return payment.claimedDueDate().isEmpty()
                ? !payment.claimDecided()
                : staleClaim(householdId, debt, payment);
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

    /**
     * Whether {@code date} is one of the bill's own dates, however far from any payment: what "Yes,
     * that was it" may claim, since a link can be months from the payment it asks about.
     */
    public boolean isOneOfItsDates(UUID householdId, Debt debt, LocalDate date) {
        if (debt.billId().isEmpty() || date == null) {
            return false;
        }
        return bills.findByIdAndHouseholdId(debt.billId().get(), householdId)
                .map(bill -> bill.datesIn(YearMonth.from(date)).contains(date))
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
     * claims it, else one that may ({@link #mayPay}; the box then starts unticked).
     */
    public Optional<DebtPayment> loggedFor(UUID householdId, Debt debt, LocalDate dueDate) {
        return handPaymentFor(householdId, debt, dueDate)
                .or(() -> mayPay(householdId, debt, dueDate));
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
        // The stored claim, wherever the payment is dated: a "Yes" months from it counts too.
        return payments.findClaiming(householdId, debt.id(), dueDate).stream().findFirst();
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

    /** How near a row a payment with no claim of its own, or a tick, may be the same money. */
    public static final int WEAK_DAYS = 3;

    /** What the loan already has for the real payment a bank row is (ADR-0086, decision 10). */
    public enum Answer {
        /** Nothing: the link pays the loan down. */
        NONE,
        /** A payment answers the chosen date: the link logs nothing more. */
        ANSWERED,
        /** A payment may be this one: the link holds the pay-down back and Needs you asks. */
        ASK
    }

    /** The rule's answer, and the payment it rests on (null for {@link Answer#NONE}). */
    public record Verdict(Answer answer, DebtPayment payment) {

        public static final Verdict NONE = new Verdict(Answer.NONE, null);

        @Override
        public String toString() {
            return "Verdict[" + answer + "]";
        }
    }

    /**
     * <b>The one rule: one real payment pays the loan down at most once, a payment that really went
     * to the loan always pays it down, and ambiguity is never silent</b> (ADR-0086, decisions 10
     * and 14). It reads <b>stored claims only</b>: every payment on the loan answers exactly one
     * bill date, the occurrence it names or the date it claims, decided as it was written ({@link
     * #claimedDue}); a bank row stands for exactly one real payment and answers the date its own
     * date claims ({@link #claimedDueForRow}).
     *
     * <ul>
     *   <li>{@link Answer#ANSWERED}: a payment answers <b>the chosen date</b> (it names that date's
     *       occurrence, or it is typed on the loan and claims it).
     *   <li>{@link Answer#ASK}, the payment that <b>may</b> be this row's ({@link #mayBe}).
     *   <li>{@link Answer#NONE}: nothing else counts, however near; the loan is paid.
     * </ul>
     *
     * The single test every door that logs a bill date's loan payment asks: the hand links, the
     * automatic marks, the check-in, Needs you and recording a held date
     * (BillPaysItsLoanArchitectureTest).
     *
     * @param rowDate the row's date, or null for no row (a date's own answer)
     * @param rowId the row being linked, or null for a form that has not saved it yet
     * @param rowAmount the row's amount, either sign, or null when not known
     */
    public Verdict verdict(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            BigDecimal rowAmount) {
        Optional<DebtPayment> chosen = answering(householdId, debt, billId, dueDate);
        if (chosen.isPresent()) {
            return new Verdict(Answer.ANSWERED, chosen.get());
        }
        return mayBe(householdId, debt, billId, dueDate, rowDate, rowId, rowAmount)
                .map(payment -> new Verdict(Answer.ASK, payment))
                .orElse(Verdict.NONE);
    }

    /**
     * A payment on the loan that <b>may</b> be this row's real payment, though it answers some
     * other date or none (ADR-0086, decisions 9, 10 and 14). Each is asked about, never decided:
     *
     * <ol>
     *   <li>one typed on the loan that claims no date and may pay the chosen one ({@link #mayPay}):
     *       an undecided one from before V100 with the date in its window, or the possible tier;
     *   <li>one that answers <b>the date the row's own date claims</b> ({@link #claimedDueForRow},
     *       never a date a different row holds): the AutoFin loan's $852.40 typed on 25 December
     *       claims the 24th, as the bank's row of the 25th does, so that row linked to 7 January is
     *       asked about, never skipped silently (round 4, item 3);
     *   <li>one typed within {@value #WEAK_DAYS} days of the row for the row's very amount that
     *       claims no date;
     *   <li>a <i>Paid from</i> tick on the date the row's own date would claim, recorded by the
     *       bill within {@value #WEAK_DAYS} days of the row at the row's amount: if they are the
     *       same money, the account and the loan would both move twice, and pairing cannot heal a
     *       row a debt payment names (round 4, item 2).
     * </ol>
     */
    public Optional<DebtPayment> mayBe(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            BigDecimal rowAmount) {
        Optional<DebtPayment> claimsNone = mayPay(householdId, debt, dueDate);
        if (claimsNone.isPresent() || rowDate == null) {
            return claimsNone;
        }
        Optional<DebtPayment> rowsOwn =
                claimedDueForRow(householdId, debt, rowDate, rowId)
                        .filter(own -> !own.equals(dueDate))
                        .flatMap(own -> answering(householdId, debt, billId, own));
        if (rowsOwn.isPresent() || rowAmount == null) {
            return rowsOwn;
        }
        BigDecimal amount = rowAmount.abs();
        Optional<DebtPayment> unclaimed =
                payments
                        .findLoggedOutsideBills(
                                householdId,
                                debt.id(),
                                rowDate.minusDays(WEAK_DAYS),
                                rowDate.plusDays(WEAK_DAYS))
                        .stream()
                        .filter(payment -> !payment.isExtraPayment())
                        .filter(payment -> payment.plannedExtraId().isEmpty())
                        .filter(payment -> payment.amount().compareTo(amount) == 0)
                        .filter(payment -> currentClaim(householdId, debt, payment).isEmpty())
                        .findFirst();
        if (unclaimed.isPresent()) {
            return unclaimed;
        }
        return nearestBillDate(householdId, debt, rowDate)
                .flatMap(near -> occurrences.findOne(householdId, billId, near))
                .filter(BillOccurrence::recordedTransaction)
                .filter(
                        tick ->
                                tick.transactionId()
                                        .filter(held -> !held.equals(rowId))
                                        .isPresent())
                .filter(
                        tick ->
                                tick.actualAmount()
                                        .filter(paid -> paid.compareTo(amount) == 0)
                                        .isPresent())
                .filter(
                        tick ->
                                tick.paidDate()
                                        .filter(paid -> daysApart(paid, rowDate) <= WEAK_DAYS)
                                        .isPresent())
                .flatMap(tick -> namedPayment(householdId, debt, tick));
    }

    private static long daysApart(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other));
    }

    /**
     * A payment on this debt that answers this date: one naming its occurrence (a tick, a link, a
     * check-in, whatever row it names), or one typed on the loan that claims it.
     */
    private Optional<DebtPayment> answering(
            UUID householdId, Debt debt, UUID billId, LocalDate date) {
        Optional<DebtPayment> named =
                occurrences
                        .findOne(householdId, billId, date)
                        .flatMap(occurrence -> namedPayment(householdId, debt, occurrence));
        return named.isPresent() ? named : handPaymentFor(householdId, debt, date);
    }

    private Optional<DebtPayment> namedPayment(
            UUID householdId, Debt debt, BillOccurrence occurrence) {
        return payments
                .findAllByHouseholdIdAndBillOccurrenceId(householdId, occurrence.id())
                .stream()
                .filter(payment -> payment.debtId().equals(debt.id()))
                .findFirst();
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
