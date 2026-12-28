package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.DebtBox;
import com.budgetowl.planlink.service.PlanLinkViews.ExistingPayment;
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

    /**
     * The payment already on this loan for the real payment a bank row is, if any (ADR-0086,
     * decision 10, 0.8.2): <b>one real payment pays the loan down at most once</b>. The single test
     * every hand link (the plan-link, a transaction's {@code planLink}, Needs you's <i>Mark
     * paid</i>, <i>Move it</i>) and <i>Record it on {debt}</i> ask, whatever the distance from the
     * row to the date it is linked to. A payment counts when it:
     *
     * <ul>
     *   <li>claims the chosen date, or may: one typed on the loan ({@link BillClaims#loggedFor}),
     *       or one already answering that date;
     *   <li>claims the date the <b>row's own date</b> claims ({@link BillClaims#claimedDue}): the
     *       Tesla loan's $886.79 typed on 25 December claims the 24th, as the bank's row of the
     *       25th does, so linking that row to 7 January finds it;
     *   <li>falls inside the row's window (a due date from ten days before the row to five after
     *       it): a payment typed on the loan then, or one answering a date of this bill then, such
     *       as a tick with the debt box on.
     * </ul>
     *
     * <p><b>The one exception:</b> a payment that answers a date by linking a <b>different</b> bank
     * row is that row's real payment, not this one's, so a weekly bill's two rows each pay. A tick
     * that recorded its own row is the person's account of this very payment, and counts.
     *
     * @param rowId the row being linked, or null for a form that has not saved it yet
     */
    Optional<DebtPayment> alreadyPaidNear(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId) {
        Optional<DebtPayment> typed = claims.loggedFor(householdId, debt, dueDate);
        if (typed.isPresent()) {
            return typed;
        }
        LocalDate from = rowDate.minusDays(StatementMatch.LATE_DAYS);
        LocalDate to = rowDate.plusDays(StatementMatch.EARLY_DAYS);
        Optional<LocalDate> claimed = claims.claimedDue(householdId, debt, rowDate, null, false);
        if (claimed.isPresent()) {
            typed = claims.loggedFor(householdId, debt, claimed.get());
            if (typed.isPresent()) {
                return typed;
            }
        }
        for (DebtPayment payment :
                payments.findLoggedOutsideBills(householdId, debt.id(), from, to)) {
            if (!payment.isExtraPayment() && payment.plannedExtraId().isEmpty()) {
                return Optional.of(payment);
            }
        }
        java.util.Set<LocalDate> dates = new java.util.LinkedHashSet<>();
        dates.add(dueDate);
        claimed.ifPresent(dates::add);
        for (BillOccurrence answered :
                occurrences.findForBillBetween(householdId, billId, from, to)) {
            dates.add(answered.dueDate());
        }
        for (LocalDate date : dates) {
            BillOccurrence answered = occurrences.findOne(householdId, billId, date).orElse(null);
            if (answered == null) {
                continue;
            }
            for (DebtPayment payment :
                    payments.findAllByHouseholdIdAndBillOccurrenceId(householdId, answered.id())) {
                UUID named = payment.planLinkTransactionId().orElse(null);
                boolean anotherRowsOwn =
                        named != null && !named.equals(rowId) && !answered.recordedTransaction();
                if (!payment.debtId().equals(debt.id()) || anotherRowsOwn) {
                    continue;
                }
                return Optional.of(payment);
            }
        }
        return Optional.empty();
    }

    /**
     * What a candidate's {@code existingPayment} says (0.8.2): the payment typed on the debt that
     * claims the date, else the payment {@link #alreadyPaidNear} finds for this row. A client
     * starts the debt box unticked with "already logged" beside it, and a person who ticks it
     * anyway sends {@code secondDebtPayment}.
     */
    Optional<ExistingPayment> existingFor(
            UUID householdId,
            UUID debtId,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId,
            Currency currency) {
        Optional<ExistingPayment> claimed =
                loggedOutsideBills(householdId, debtId, dueDate, currency);
        if (claimed.isPresent() || rowDate == null) {
            return claimed;
        }
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .flatMap(
                        debt -> alreadyPaidNear(householdId, debt, billId, dueDate, rowDate, rowId))
                .map(
                        payment ->
                                new ExistingPayment(
                                        Money.of(payment.amount(), currency), payment.paidDate()));
    }

    /** The payment a link of {@code rowId} logged for this bill date, if any. */
    Optional<DebtPayment> loggedByRow(UUID householdId, UUID occurrenceId, UUID rowId) {
        return payments.findAllByHouseholdIdAndBillOccurrenceId(householdId, occurrenceId).stream()
                .filter(
                        payment ->
                                payment.planLinkTransactionId().filter(rowId::equals).isPresent())
                .findFirst();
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
