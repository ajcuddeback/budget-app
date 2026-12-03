package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A card the weekly check-in asks about: <em>Did you pay Amex?</em>
 *
 * @param minimumPayment the minimum in force of the debt the card is linked to, or null
 */
public record CardDue(
        UUID accountId, String name, LocalDate dueDate, Money owed, Money minimumPayment) {

    @Override
    public String toString() {
        return "CardDue[accountId=" + accountId + ", dueDate=" + dueDate + "]";
    }
}
