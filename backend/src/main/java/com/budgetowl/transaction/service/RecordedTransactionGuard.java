package com.budgetowl.transaction.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * One plan item per recorded transaction (ADR-0045, #88 and #89).
 *
 * <p>A transaction a debt payment or a goal contribution recorded is that plan item's: undoing the
 * plan item deletes it. Anything else linked to it (a bill payment, a paycheck, an envelope entry,
 * a contribution or a payment of another kind) would go on counting money nothing records. Every
 * place that links a plan item to an existing transaction asks here first, as it asks {@code
 * BillOccurrenceRepository} and {@code IncomeReceiptRepository} for the other two kinds.
 *
 * <p>Read-only look-ups, always household-scoped. No transaction of its own: it joins the caller's.
 */
@Component
public class RecordedTransactionGuard {

    private final DebtPaymentRepository debtPayments;
    private final GoalContributionRepository goalContributions;

    public RecordedTransactionGuard(
            DebtPaymentRepository debtPayments, GoalContributionRepository goalContributions) {
        this.debtPayments = debtPayments;
        this.goalContributions = goalContributions;
    }

    /**
     * @throws ConflictException {@code transaction-recorded-by-debt-payment}
     */
    public void requireNotRecordedByDebtPayment(UUID householdId, UUID transactionId) {
        if (debtPayments.existsRecordedBy(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_DEBT_PAYMENT,
                    "a debt payment recorded this transaction");
        }
    }

    /**
     * @throws ConflictException {@code transaction-recorded-by-goal}
     */
    public void requireNotRecordedByGoal(UUID householdId, UUID transactionId) {
        if (goalContributions.existsRecordedBy(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_GOAL,
                    "a goal contribution recorded this transaction");
        }
    }

    /** Both, for a plan item that is neither. */
    public void requireNotRecordedByDebtPaymentOrGoal(UUID householdId, UUID transactionId) {
        requireNotRecordedByDebtPayment(householdId, transactionId);
        requireNotRecordedByGoal(householdId, transactionId);
    }
}
