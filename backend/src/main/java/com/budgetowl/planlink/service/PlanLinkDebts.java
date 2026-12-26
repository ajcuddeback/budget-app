package com.budgetowl.planlink.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtKind;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtBox;
import com.budgetowl.planlink.service.PlanLinkViews.ExistingPayment;
import java.time.LocalDate;
import java.time.YearMonth;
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
    private final AccountRepository accounts;
    private final DebtBox box;

    PlanLinkDebts(
            DebtRepository debts,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments,
            AccountRepository accounts,
            DebtBox box) {
        this.debts = debts;
        this.occurrences = occurrences;
        this.payments = payments;
        this.accounts = accounts;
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
     * no bill, in the month of {@code dueDate} <b>or the month of {@code paidOn}</b>, which may be
     * this very payment logged on the debt's own page. Otherwise empty, and a person decides.
     *
     * <p>Both months (#176 review, F1): the statement matcher answers a due date up to ten days
     * after the row, so a payment logged by hand on 29 December may be the one the lender's pull on
     * 30 December makes for the 1 January date.
     *
     * @param paidOn the date the money left: the row's, which may be in another month than the due
     *     date it answers
     */
    Optional<Debt> paidAutomatically(
            UUID householdId, UUID billId, LocalDate dueDate, LocalDate paidOn, Currency base) {
        return payingDebtOf(householdId, billId, base)
                .filter(debt -> debt.kind() == DebtKind.INSTALLMENT)
                .filter(debt -> !debt.isBalanceFromAccount())
                .filter(debt -> !heldAtACard(householdId, debt))
                .filter(
                        debt ->
                                loggedOutsideBills(householdId, debt.id(), dueDate, base).isEmpty()
                                        && loggedOutsideBills(householdId, debt.id(), paidOn, base)
                                                .isEmpty());
    }

    /** A manually tracked debt held at a card: its payments are the card's (#176, G3). */
    boolean heldAtACard(UUID householdId, Debt debt) {
        return debt.accountId()
                .flatMap(held -> accounts.findByIdAndHouseholdId(held, householdId))
                .filter(Account::isCard)
                .isPresent();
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
        YearMonth month = YearMonth.from(dueDate);
        return payments
                .findLoggedOutsideBills(householdId, debtId, month.atDay(1), month.atEndOfMonth())
                .stream()
                .findFirst()
                .map(
                        payment ->
                                new ExistingPayment(
                                        Money.of(payment.amount(), currency), payment.paidDate()));
    }

    private static boolean inPlan(Debt debt, Currency base) {
        return !debt.isPaidOff() && !debt.isArchived() && debt.currency().equals(base);
    }
}
