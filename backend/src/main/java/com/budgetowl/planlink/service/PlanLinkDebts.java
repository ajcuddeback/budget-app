package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.DebtBox;
import com.budgetowl.planlink.service.PlanLinkViews.ExistingPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The debt a bill pays off that a payment can be recorded on, by the weekly check-in's own rule
 * (CheckInPictures): linked to the bill, not archived, not paid off, and in the household's base
 * currency, because the prompt's amount is the bill's and a bill is always in the base currency.
 * Household-scoped read; no transaction of its own.
 */
@Component
class PlanLinkDebts {

    private final DebtRepository debts;

    private final BillOccurrenceRepository occurrences;
    private final DebtPaymentRepository payments;
    private final DebtBox box;
    private final BillClaims claims;

    PlanLinkDebts(
            DebtRepository debts,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments,
            DebtBox box,
            BillClaims claims) {
        this.claims = claims;
        this.debts = debts;
        this.occurrences = occurrences;
        this.payments = payments;
        this.box = box;
    }

    /**
     * The bill's debt when a client should offer "Also record this against {debt}" ({@link
     * DebtBox}, L6): what the candidate reads say in {@code debtPrompt}. The attach itself still
     * accepts {@link #payingDebtOf} and refuses a card's with {@code pay-the-card}.
     */
    Optional<Debt> promptedFor(UUID householdId, UUID billId, Currency base) {
        return debts.findByHouseholdIdAndBillId(householdId, billId)
                .filter(debt -> box.applies(householdId, debt, base));
    }

    /** {@link #promptedFor}, by the debt's id. */
    Optional<Debt> prompted(UUID householdId, UUID debtId, Currency base) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .filter(debt -> box.applies(householdId, debt, base));
    }

    /**
     * The debt a payment of this bill pays down on its own, when Budget Owl can be sure (#176,
     * AG2): <b>the one rule every place a bill is marked paid asks</b>, so the statement-name
     * matcher, a charge rule, Needs you's <i>Mark paid</i> and the clients' default for the debt
     * box cannot drift apart again.
     *
     * <p>Sure means: the bill pays a debt in the plan in the base currency ({@link #payingDebtOf});
     * it is an installment debt kept by hand, so neither a card in the plan (paid by card payments)
     * nor a manual debt held at a card (#176 phase 2); and nothing has been logged on it, answering
     * no bill and toward no planned extra, claims this bill date ({@link BillClaims}), which may be
     * this very payment logged on the debt's own page. Otherwise empty, and a person decides.
     *
     * <p>Keyed on the occurrence, never a calendar month (the phase-2 review's follow-up 1): the
     * statement matcher answers a due date up to ten days after the row, so the 31 December payment
     * logged by hand is the one the lender's pull on 2 January makes for the 1 January date, and a
     * planned extra paid that month never stands in for the regular payment.
     */
    Optional<Debt> paidAutomatically(
            UUID householdId, UUID billId, LocalDate dueDate, Currency base) {
        return paidByItsBill(householdId, billId, base)
                // A payment that claims this date, or may, holds it back: asked, never paid twice.
                .filter(debt -> !claims.heldForAHandPayment(householdId, debt, dueDate));
    }

    /**
     * The debt a payment of this bill would pay down by itself, before asking whether a payment
     * logged by hand already did ({@link BillClaims#paysDownByItself}).
     */
    Optional<Debt> paidByItsBill(UUID householdId, UUID billId, Currency base) {
        return payingDebtOf(householdId, billId, base)
                .filter(debt -> claims.paysDownByItself(householdId, debt, base));
    }

    /** How near a row a payment with no claim of its own, or a tick, may be the same money. */
    static final int WEAK_DAYS = 3;

    /** What the loan already has for the real payment a bank row is (ADR-0086, decision 10). */
    enum Answer {
        /** Nothing: the link pays the loan down. */
        NONE,
        /** A payment answers the chosen date: the link logs nothing more. */
        ANSWERED,
        /** A payment may be this one: the link holds the pay-down back and Needs you asks. */
        ASK
    }

    /** The rule's answer, and the payment it rests on (null for {@link Answer#NONE}). */
    record Verdict(Answer answer, DebtPayment payment) {

        static final Verdict NONE = new Verdict(Answer.NONE, null);

        @Override
        public String toString() {
            return "Verdict[" + answer + "]";
        }
    }

    /**
     * <b>One real payment pays the loan down at most once, and a payment that really went to the
     * loan always pays it down; ambiguity is never silent</b> (ADR-0086, decision 10, claim-based
     * since the review of 6645e877, round 4 on ba28a2a2). Every payment on the loan answers exactly
     * one bill date: the occurrence it names, or the date it claims ({@link BillClaims#claimedDue},
     * stable: from its own date, the bill's dates and what it names, never from what other payments
     * have reached). A bank row stands for exactly one real payment.
     *
     * <ul>
     *   <li>{@link Answer#ANSWERED}: a payment answers <b>the chosen date</b> (it names that date's
     *       occurrence, or it is typed on the loan and claims it).
     *   <li>{@link Answer#ASK}, the payment that <b>may</b> be this row's ({@link #mayBe}).
     *   <li>{@link Answer#NONE}: nothing else counts, however near; the loan is paid.
     * </ul>
     *
     * The single test every hand link (the plan-link, a transaction's {@code planLink}, Needs you's
     * <i>Mark paid</i>, the occurrence {@code PUT}'s link), a check-in's linked charge and the
     * extra offer ask.
     *
     * @param rowId the row being linked, or null for a form that has not saved it yet
     * @param rowAmount the row's amount, either sign, or null when not known
     */
    Verdict verdict(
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
     * other date or none (ADR-0086, decisions 9 and 10). Each is asked about, never decided:
     *
     * <ol>
     *   <li>one typed on the loan that only may claim the chosen date (the possible tier, {@link
     *       BillClaims#possibleHandPaymentFor});
     *   <li>one that answers <b>the date the row's own date claims</b> ({@link
     *       BillClaims#claimedDueForRow}, never a date a different row holds): the Tesla loan's
     *       $886.79 typed on 25 December claims the 24th, as the bank's row of the 25th does, so
     *       that row linked to 7 January is asked about, never skipped silently (round 4, item 3);
     *   <li>one typed within {@value #WEAK_DAYS} days of the row for the row's very amount that
     *       claims no date;
     *   <li>a <i>Paid from</i> tick on the date the row's own date would claim, recorded by the
     *       bill within {@value #WEAK_DAYS} days of the row at the row's amount: if they are the
     *       same money, the account and the loan would both move twice, and pairing cannot heal a
     *       row a debt payment names (round 4, item 2).
     * </ol>
     */
    Optional<DebtPayment> mayBe(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            BigDecimal rowAmount) {
        Optional<DebtPayment> possible = claims.possibleHandPaymentFor(householdId, debt, dueDate);
        if (possible.isPresent() || rowDate == null) {
            return possible;
        }
        Optional<DebtPayment> rowsOwn =
                claims.claimedDueForRow(householdId, debt, rowDate, rowId)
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
                        .filter(payment -> claims.claimedDue(householdId, debt, payment).isEmpty())
                        .findFirst();
        if (unclaimed.isPresent()) {
            return unclaimed;
        }
        return claims.nearestBillDate(householdId, debt, rowDate)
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
                                        .filter(
                                                paid ->
                                                        Math.abs(
                                                                        ChronoUnit.DAYS.between(
                                                                                paid, rowDate))
                                                                <= WEAK_DAYS)
                                        .isPresent())
                .flatMap(
                        tick ->
                                payments
                                        .findAllByHouseholdIdAndBillOccurrenceId(
                                                householdId, tick.id())
                                        .stream()
                                        .filter(payment -> payment.debtId().equals(debt.id()))
                                        .findFirst());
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
                        .flatMap(
                                occurrence ->
                                        payments
                                                .findAllByHouseholdIdAndBillOccurrenceId(
                                                        householdId, occurrence.id())
                                                .stream()
                                                .filter(
                                                        payment ->
                                                                payment.debtId().equals(debt.id()))
                                                .findFirst());
        return named.isPresent() ? named : claims.handPaymentFor(householdId, debt, date);
    }

    /**
     * What a candidate's {@code existingPayment} says (0.8.2): the payment typed on the debt that
     * claims the date, else the payment {@link #verdict} rests on for this row, answered or asked.
     * A client starts the debt box unticked with "already logged" beside it, and a person who ticks
     * it anyway sends {@code secondDebtPayment}.
     */
    Optional<ExistingPayment> existingFor(
            UUID householdId,
            UUID debtId,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            BigDecimal rowAmount,
            Currency currency) {
        Optional<ExistingPayment> claimed =
                loggedOutsideBills(householdId, debtId, dueDate, currency);
        if (claimed.isPresent() || rowDate == null) {
            return claimed;
        }
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .map(debt -> verdict(householdId, debt, billId, dueDate, rowDate, rowId, rowAmount))
                .map(Verdict::payment)
                .map(
                        payment ->
                                new ExistingPayment(
                                        Money.of(payment.amount(), currency), payment.paidDate()));
    }

    /** {@link BillClaims#heldForAHandPayment}. */
    boolean heldForAHandPayment(UUID householdId, Debt debt, LocalDate dueDate) {
        return claims.heldForAHandPayment(householdId, debt, dueDate);
    }

    /** A manually tracked debt held at a card: its payments are the card's (#176, G3). */
    boolean heldAtACard(UUID householdId, Debt debt) {
        return claims.heldAtACard(householdId, debt);
    }

    Optional<Debt> payingDebtOf(UUID householdId, UUID billId, Currency base) {
        return debts.findByHouseholdIdAndBillId(householdId, billId)
                .filter(debt -> inPlan(debt, base));
    }

    /** The debt linked to this bill, whatever state it is in. */
    Optional<Debt> linkedTo(UUID householdId, UUID billId) {
        return debts.findByHouseholdIdAndBillId(householdId, billId);
    }

    /** The debt linked to this bill, whatever state it is in: what an un-pay locks (#113). */
    List<UUID> linkedDebtIds(UUID householdId, UUID billId) {
        return debts.findByHouseholdIdAndBillId(householdId, billId).map(Debt::id).stream()
                .toList();
    }

    /**
     * Whether the bill at this date is paid with nothing behind it, its debt payment already in.
     */
    boolean paidAndLogged(UUID householdId, UUID billId, LocalDate dueDate) {
        return occurrences
                .findOne(householdId, billId, dueDate)
                .filter(BillOccurrence::isPaidWithoutTransaction)
                .map(row -> payments.existsForOccurrence(householdId, row.id()))
                .orElse(false);
    }

    /**
     * A payment logged on the debt, answering no bill, in the occurrence's month (the period the
     * occurrence belongs to): it may be this very payment, so a client asks unticked (#113).
     */
    Optional<ExistingPayment> loggedOutsideBills(
            UUID householdId, UUID debtId, LocalDate dueDate, Currency currency) {
        // The payment that claims this bill date (BillClaims), not any in its calendar month.
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .flatMap(debt -> claims.loggedFor(householdId, debt, dueDate))
                .map(
                        payment ->
                                new ExistingPayment(
                                        Money.of(payment.amount(), currency), payment.paidDate()));
    }

    private static boolean inPlan(Debt debt, Currency base) {
        return !debt.isPaidOff() && !debt.isArchived() && debt.currency().equals(base);
    }
}
