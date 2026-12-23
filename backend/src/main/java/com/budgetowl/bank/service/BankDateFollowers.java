package com.budgetowl.bank.service;

import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * When a recorded row takes the bank's date ("Same one"), the plan items dated by that row take it
 * too, as they do when the bank's row is used directly (rule 30). A paycheck keeps its pay date,
 * which is what identifies it.
 *
 * <p>No transaction of its own: it joins the answer's, which holds the row's lock.
 */
@Component
class BankDateFollowers {

    private final DebtPaymentService debtPayments;
    private final BillOccurrenceRepository occurrences;
    private final GoalContributionRepository contributions;

    BankDateFollowers(
            DebtPaymentService debtPayments,
            BillOccurrenceRepository occurrences,
            GoalContributionRepository contributions) {
        this.debtPayments = debtPayments;
        this.occurrences = occurrences;
        this.contributions = contributions;
    }

    void follow(UUID householdId, UUID transactionId, LocalDate date) {
        // Debts before bills, the lock order every money action takes.
        debtPayments.followBankDate(householdId, transactionId, date);
        occurrences
                .findByTransaction(householdId, transactionId)
                .ifPresent(occurrence -> occurrence.paidOnBankDate(date));
        contributions
                .findByTransaction(householdId, transactionId)
                .ifPresent(contribution -> contribution.on(date));
    }
}
