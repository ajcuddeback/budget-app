package com.budgetowl.card.persistence;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A payment into a card: the transfer leg arriving on it, where the money came from, and how many
 * items it paid any of.
 */
public record CardPaymentRow(
        UUID transactionId,
        UUID transferGroupId,
        LocalDate date,
        BigDecimal amount,
        UUID fromAccountId,
        Long itemsPaid,
        UUID groupId) {

    @Override
    public String toString() {
        return "CardPaymentRow[transferGroupId=" + transferGroupId + "]";
    }
}
