package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One cash back: its ledger row's date and amount, and where the money went.
 *
 * @param statementCredit whether it is a credit on the card itself, lowering what it owes; else a
 *     deposit into {@code accountId}
 * @param recordedTransaction whether it wrote its row (undo deletes it) or used one already there
 * @param fromBank whether the row is the bank's own (or a statement's): undo then leaves the row
 */
public record CashBackView(
        UUID id,
        UUID cardAccountId,
        UUID transactionId,
        LocalDate date,
        Money amount,
        UUID accountId,
        String accountName,
        boolean statementCredit,
        boolean recordedTransaction,
        boolean fromBank) {

    @Override
    public String toString() {
        return "CashBackView[id=" + id + "]";
    }
}
