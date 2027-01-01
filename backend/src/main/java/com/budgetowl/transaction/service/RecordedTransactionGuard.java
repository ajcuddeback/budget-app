package com.budgetowl.transaction.service;

import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.util.ArrayList;
import java.util.List;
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
    private final BillOccurrenceRepository billOccurrences;
    private final IncomeReceiptRepository incomeReceipts;
    private final TransactionRepository transactions;
    private final CardCashBackRepository cashBacks;
    private final InvestmentMoveRepository investmentMoves;

    public RecordedTransactionGuard(
            DebtPaymentRepository debtPayments,
            GoalContributionRepository goalContributions,
            BillOccurrenceRepository billOccurrences,
            IncomeReceiptRepository incomeReceipts,
            TransactionRepository transactions,
            CardCashBackRepository cashBacks,
            InvestmentMoveRepository investmentMoves) {
        this.investmentMoves = investmentMoves;
        this.debtPayments = debtPayments;
        this.goalContributions = goalContributions;
        this.billOccurrences = billOccurrences;
        this.incomeReceipts = incomeReceipts;
        this.transactions = transactions;
        this.cashBacks = cashBacks;
    }

    /**
     * One owner per transaction (#112): a bill occurrence or a paycheck already linked to it, by
     * any route, means a debt payment, goal contribution or envelope entry may not link it too. The
     * caller holds the transaction's row lock, as the attach endpoint does, so the two cannot both
     * pass this check.
     *
     * @throws ConflictException {@code transaction-already-planned}
     */
    public void requireNotLinkedToBillOrPaycheck(UUID householdId, UUID transactionId) {
        // Every route that links an existing row to a plan item passes through here, a debt
        // payment's and a goal's included: a balance correction is neither income nor spending, so
        // none may claim it (#133).
        if (transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .filter(row -> row.isBalanceCorrection())
                .isPresent()) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED,
                    "a balance correction cannot be linked to anything in the plan");
        }
        requireNotCashBack(householdId, transactionId);
        if (billOccurrences.findByTransaction(householdId, transactionId).isPresent()
                || incomeReceipts.findByTransaction(householdId, transactionId).isPresent()) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "a bill or a paycheck already owns this transaction");
        }
    }

    /**
     * A debt payment's row, recorded by it or only named by it (#170, "Match to a bill or debt"),
     * is that payment's money: an envelope, a goal, a bill or a paycheck linking it too would count
     * it twice.
     *
     * @throws ConflictException {@code transaction-recorded-by-debt-payment} when the payment wrote
     *     the row; {@code transaction-already-planned} when it names a row recorded another way
     */
    public void requireNotRecordedByDebtPayment(UUID householdId, UUID transactionId) {
        if (debtPayments.existsRecordedBy(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_DEBT_PAYMENT,
                    "a debt payment recorded this transaction");
        }
        if (debtPayments.existsByHouseholdIdAndTransactionId(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED, "a debt payment owns this transaction");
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

    /** Both, for a plan item that is neither; and never a card's cash back. */
    public void requireNotRecordedByDebtPaymentOrGoal(UUID householdId, UUID transactionId) {
        requireNotCashBack(householdId, transactionId);
        requireNotRecordedByDebtPayment(householdId, transactionId);
        requireNotRecordedByGoal(householdId, transactionId);
    }

    /**
     * A saving-up bill's move back from savings (ADR-0093, M2) is its payment's, both legs: linking
     * either elsewhere would count the same money twice.
     *
     * @throws ConflictException {@code transaction-recorded-by-bill}
     */
    public void requireNotFundMove(UUID householdId, UUID transactionId) {
        List<UUID> legs = new ArrayList<>();
        legs.add(transactionId);
        transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .flatMap(row -> row.transferGroupId())
                .ifPresent(
                        group ->
                                transactions
                                        .findTransferLegs(householdId, group)
                                        .forEach(leg -> legs.add(leg.id())));
        if (!billOccurrences.findByFundMove(householdId, legs).isEmpty()) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "this is a bill's move back from savings; undo the payment first");
        }
    }

    /**
     * Cash back a card earned (#148) is money in that its record owns, recorded or used from the
     * bank: linking it to a bill, a paycheck, a debt payment, a goal or an envelope would count the
     * same money twice.
     *
     * @throws ConflictException {@code transaction-already-planned}
     */
    public void requireNotCashBack(UUID householdId, UUID transactionId) {
        requireNotFundMove(householdId, transactionId);
        if (cashBacks.existsByHouseholdIdAndTransactionId(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "this transaction is a card's cash back");
        }
        // Money moved to or from an investment (#161) is neither spending nor income, so no bill,
        // paycheck, debt payment, goal or envelope may count it too.
        if (investmentMoves.existsByHouseholdIdAndTransactionId(householdId, transactionId)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "this transaction is money moved to or from an investment");
        }
    }
}
