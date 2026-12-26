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
 * @param groupId the lump sum it was part of, or null for a payment of one card
 * @param counted what it counts toward the month's planned extra (#172), or null; only the card's
 *     page reads it
 */
public record CardPaymentView(
        UUID transferGroupId,
        UUID transactionId,
        LocalDate date,
        Money amount,
        UUID fromAccountId,
        String fromAccountName,
        long itemsPaid,
        UUID groupId,
        CardPaymentExtras.Counted counted) {

    /** A payment, with nothing said of a planned extra. */
    public CardPaymentView(
            UUID transferGroupId,
            UUID transactionId,
            LocalDate date,
            Money amount,
            UUID fromAccountId,
            String fromAccountName,
            long itemsPaid,
            UUID groupId) {
        this(
                transferGroupId,
                transactionId,
                date,
                amount,
                fromAccountId,
                fromAccountName,
                itemsPaid,
                groupId,
                null);
    }

    /** The same payment, counting {@code what} toward a planned extra. */
    public CardPaymentView counting(CardPaymentExtras.Counted what) {
        return new CardPaymentView(
                transferGroupId,
                transactionId,
                date,
                amount,
                fromAccountId,
                fromAccountName,
                itemsPaid,
                groupId,
                what);
    }

    @Override
    public String toString() {
        return "CardPaymentView[transferGroupId=" + transferGroupId + "]";
    }
}
