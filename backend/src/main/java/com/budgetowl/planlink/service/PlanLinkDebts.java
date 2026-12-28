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

    /** How near a row a payment typed on the loan with no claim of its own is weak evidence. */
    static final int WEAK_DAYS = 3;

    /**
     * The payment already on this loan for the real payment a bank row is, if any (ADR-0086,
     * decision 10, claim-based since the review of 6645e877): <b>one real payment pays the loan
     * down at most once, and a payment that really went to the loan always pays it down</b>. Every
     * payment on the loan answers exactly one bill date (the occurrence it names, or the date it
     * claims, {@link BillClaims#claimedDue}), and a row stands for exactly one real payment. So a
     * payment answers this row only when it answers:
     *
     * <ol>
     *   <li><b>the chosen date</b>: it names that date's occurrence, or it is typed on the loan and
     *       claims it ({@link BillClaims#handPaymentFor}); or
     *   <li><b>the date the row's own date claims</b> ({@link BillClaims#claimedDueForRow}), which
     *       is never a date a different row already holds: the Tesla loan's $886.79 typed on 25
     *       December claims the 24th, as the bank's row of the 25th does, so linking that row to 7
     *       January finds it; the last installment, paid by its own row, is never found.
     * </ol>
     *
     * Nothing else counts, however near: a payment near the row that answers neither date is
     * another installment's, and the loan is paid. The single test every hand link (the plan-link,
     * a transaction's {@code planLink}, Needs you's <i>Mark paid</i>, the occurrence {@code PUT}'s
     * link, a check-in's attach) and the extra offer ask. Where the evidence is weak, {@link
     * #weakEvidence} asks instead.
     *
     * @param rowId the row being linked, or null for a form that has not saved it yet
     */
    Optional<DebtPayment> alreadyAnswered(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId) {
        Optional<DebtPayment> chosen = answering(householdId, debt, billId, dueDate);
        if (chosen.isPresent()) {
            return chosen;
        }
        return claims.claimedDueForRow(householdId, debt, rowDate, rowId)
                .filter(own -> !own.equals(dueDate))
                .flatMap(own -> answering(householdId, debt, billId, own));
    }

    /**
     * A payment on the loan that <b>may</b> be this row's real payment though it answers neither of
     * {@link #alreadyAnswered}'s dates (ADR-0086, decisions 9 and 10): one typed on the loan that
     * only may claim the chosen date (the possible tier, {@link
     * BillClaims#possibleHandPaymentFor}), or one typed within {@value #WEAK_DAYS} days of the row
     * for the row's very amount that claims no date at all. Ambiguity is never silent: a link that
     * would pay by itself holds the pay-down back instead, and Needs you asks <i>"Was your {amount}
     * payment on {date} the {due} payment for {bill}?"</i>. A person's own tick pays, as asked.
     */
    Optional<DebtPayment> weakEvidence(
            UUID householdId,
            Debt debt,
            LocalDate dueDate,
            LocalDate rowDate,
            BigDecimal rowAmount) {
        Optional<DebtPayment> possible = claims.possibleHandPaymentFor(householdId, debt, dueDate);
        if (possible.isPresent() || rowDate == null || rowAmount == null) {
            return possible;
        }
        return payments
                .findLoggedOutsideBills(
                        householdId,
                        debt.id(),
                        rowDate.minusDays(WEAK_DAYS),
                        rowDate.plusDays(WEAK_DAYS))
                .stream()
                .filter(payment -> !payment.isExtraPayment())
                .filter(payment -> payment.plannedExtraId().isEmpty())
                .filter(payment -> payment.amount().compareTo(rowAmount.abs()) == 0)
                .filter(payment -> claims.claimedDue(householdId, debt, payment).isEmpty())
                .findFirst();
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
     * claims the date, else the payment {@link #alreadyAnswered} finds for this row, else the one
     * {@link #weakEvidence} would ask about. A client starts the debt box unticked with "already
     * logged" beside it, and a person who ticks it anyway sends {@code secondDebtPayment}.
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
                .flatMap(
                        debt ->
                                alreadyAnswered(householdId, debt, billId, dueDate, rowDate, rowId)
                                        .or(
                                                () ->
                                                        weakEvidence(
                                                                householdId,
                                                                debt,
                                                                dueDate,
                                                                rowDate,
                                                                rowAmount)))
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
