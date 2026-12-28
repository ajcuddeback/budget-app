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
     * Whether something already pays down the loan for the real payment a bank row is (0.8.2
     * review, M1), so a link of that row to {@code dueDate} must not log another. The row may be
     * linked to a date it is not near, so the date the row's <b>own</b> date claims is read too:
     *
     * <ul>
     *   <li>a payment typed on the debt claims {@code dueDate}, or may ({@link
     *       BillClaims#heldForAHandPayment});
     *   <li>a payment typed on the debt claims the date the row's own date claims ({@link
     *       BillClaims#claimedDue}, the matcher's window around the row);
     *   <li>another date of the bill inside the row's window already has a payment on the loan that
     *       names no bank row, or this one (a tick with the debt box, a check-in's). A payment
     *       another row logged is another real payment, so a weekly bill's two rows each count.
     * </ul>
     */
    boolean alreadyPaidNear(
            UUID householdId,
            Debt debt,
            UUID billId,
            LocalDate dueDate,
            LocalDate rowDate,
            UUID rowId) {
        if (claims.heldForAHandPayment(householdId, debt, dueDate)) {
            return true;
        }
        if (rowDate == null) {
            return false;
        }
        Optional<LocalDate> claimed = claims.claimedDue(householdId, debt, rowDate, null, false);
        if (claimed.isPresent() && claims.loggedFor(householdId, debt, claimed.get()).isPresent()) {
            return true;
        }
        for (BillOccurrence other :
                occurrences.findForBillBetween(
                        householdId,
                        billId,
                        rowDate.minusDays(StatementMatch.LATE_DAYS),
                        rowDate.plusDays(StatementMatch.EARLY_DAYS))) {
            if (other.dueDate().equals(dueDate)) {
                continue;
            }
            for (DebtPayment payment :
                    payments.findAllByHouseholdIdAndBillOccurrenceId(householdId, other.id())) {
                UUID named = payment.planLinkTransactionId().orElse(null);
                if (named == null || named.equals(rowId)) {
                    return true;
                }
            }
        }
        return false;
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
