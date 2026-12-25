package com.budgetowl.debt.persistence;

import java.util.UUID;

/**
 * The debt payment a ledger row is the money of (#170), for the row's chip: the debt by name, and
 * whether the payment wrote the row (then deleting the payment deletes the row) or only names it.
 */
public record SettlingPayment(
        UUID transactionId,
        UUID paymentId,
        UUID debtId,
        String debtName,
        boolean recordedTransaction) {

    /** Names a debt; never printed. */
    @Override
    public String toString() {
        return "SettlingPayment[paymentId=" + paymentId + "]";
    }
}
