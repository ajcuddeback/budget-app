package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A payment into a card.
 *
 * @param transferGroupId the transfer; deleting it is the undo
 * @param transactionId the card's leg of it
 * @param itemsPaid how many items it paid any part of
 */
public record CardPaymentView(
        UUID transferGroupId,
        UUID transactionId,
        LocalDate date,
        Money amount,
        UUID fromAccountId,
        String fromAccountName,
        long itemsPaid) {

    @Override
    public String toString() {
        return "CardPaymentView[transferGroupId=" + transferGroupId + "]";
    }
}
