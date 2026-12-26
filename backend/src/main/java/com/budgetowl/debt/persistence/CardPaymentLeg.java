package com.budgetowl.debt.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A card payment: the money arriving on the card (its leg of the transfer), and the account it came
 * from.
 *
 * @param amount what arrived on the card, positive
 */
public record CardPaymentLeg(
        UUID transactionId,
        UUID transferGroupId,
        UUID cardId,
        String cardName,
        LocalDate date,
        BigDecimal amount,
        UUID fromAccountId,
        String fromAccountName,
        String currency) {

    /** Amounts and names are never logged. */
    @Override
    public String toString() {
        return "CardPaymentLeg[transferGroupId=" + transferGroupId + "]";
    }
}
