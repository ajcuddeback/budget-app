package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtRepository;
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

    PlanLinkDebts(
            DebtRepository debts,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments) {
        this.debts = debts;
        this.occurrences = occurrences;
        this.payments = payments;
    }

    Optional<Debt> payingDebtOf(UUID householdId, UUID billId, Currency base) {
        return debts.findByHouseholdIdAndBillId(householdId, billId)
                .filter(debt -> inPlan(debt, base));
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

    Optional<Debt> inPlan(UUID householdId, UUID debtId, Currency base) {
        return debts.findByIdAndHouseholdId(debtId, householdId).filter(debt -> inPlan(debt, base));
    }

    private static boolean inPlan(Debt debt, Currency base) {
        return !debt.isPaidOff() && !debt.isArchived() && debt.currency().equals(base);
    }
}
