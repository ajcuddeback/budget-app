package com.budgetowl.planlink.service;

import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import java.util.Currency;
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

    PlanLinkDebts(DebtRepository debts) {
        this.debts = debts;
    }

    Optional<Debt> payingDebtOf(UUID householdId, UUID billId, Currency base) {
        return debts.findByHouseholdIdAndBillId(householdId, billId)
                .filter(debt -> inPlan(debt, base));
    }

    Optional<Debt> inPlan(UUID householdId, UUID debtId, Currency base) {
        return debts.findByIdAndHouseholdId(debtId, householdId).filter(debt -> inPlan(debt, base));
    }

    private static boolean inPlan(Debt debt, Currency base) {
        return !debt.isPaidOff() && !debt.isArchived() && debt.currency().equals(base);
    }
}
