package com.budgetowl.bank.service;

import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.investmove.service.InvestmentMoveService;
import com.budgetowl.transaction.domain.Transaction;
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
    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final GoalContributionRepository contributions;
    private final InvestmentMoveService investmentMoves;

    BankDateFollowers(
            DebtPaymentService debtPayments,
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            GoalContributionRepository contributions,
            InvestmentMoveService investmentMoves) {
        this.investmentMoves = investmentMoves;
        this.bills = bills;
        this.debtPayments = debtPayments;
        this.occurrences = occurrences;
        this.contributions = contributions;
    }

    /**
     * The investment the recorded row is filed to (#161), taken before the answer takes the
     * account: the investment, then the account, then the row (ADR-0079).
     */
    void holdInvestment(UUID householdId, UUID transactionId) {
        investmentMoves.holdForRow(householdId, transactionId);
    }

    /** Once the row has the bank's date: what its move did to the value moves to that day too. */
    void followMoved(UUID householdId, Transaction recorded) {
        investmentMoves.followBankDate(householdId, recorded);
    }

    void follow(UUID householdId, UUID transactionId, LocalDate date) {
        // Debts, then the bill, then the contribution: the order every money action locks in.
        debtPayments.followBankDate(householdId, transactionId, date);
        occurrences
                .findBillIdByTransaction(householdId, transactionId)
                .ifPresent(billId -> bills.findByIdAndHouseholdIdForUpdate(billId, householdId));
        occurrences
                .findByTransaction(householdId, transactionId)
                .ifPresent(occurrence -> occurrence.paidOnBankDate(date));
        contributions
                .lockByTransaction(householdId, transactionId)
                .ifPresent(
                        contribution -> {
                            if (contributions.isFund(householdId, contribution.goalId())) {
                                // A bill fund's set-aside keeps its label month (ADR-0093, N1).
                                contribution.redateKeepingLabel(date);
                            } else {
                                contribution.on(date);
                            }
                        });
    }
}
