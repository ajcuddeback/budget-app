package com.budgetowl.income.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One paycheck as a surface sees it (ADR-0044).
 *
 * @param plannedAmount the plan figure under the terms in effect on {@code payDate}: the low end
 *     for hourly pay
 * @param receivedAmount what arrived, once marked received; null before
 * @param recordedTransaction true when receiving it wrote {@code transactionId} (#87)
 * @param received false for the common case: no row exists and the paycheck counts its plan
 */
public record PaycheckView(
        UUID incomeSourceId,
        LocalDate payDate,
        Money plannedAmount,
        Money receivedAmount,
        UUID transactionId,
        boolean received,
        boolean recordedTransaction) {

    /**
     * Marked received with no deposit behind it (#116): a tap from before receiving always recorded
     * or linked one (#115), or one whose deposit was later deleted. A deposit may be linked to it,
     * which fills it in rather than receiving it twice.
     */
    public boolean receivedWithoutDeposit() {
        return received && transactionId == null;
    }

    /** What the period counts for it: what arrived, else the plan. */
    public Money counted() {
        return received ? receivedAmount : plannedAmount;
    }

    /** Redacted — see {@code IncomeView}. */
    @Override
    public String toString() {
        return "PaycheckView[payDate=" + payDate + ", received=" + received + "]";
    }
}
