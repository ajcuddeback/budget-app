package com.budgetowl.card.service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * <b>Pay from</b>: one transfer from {@code fromAccountId} into the card, paying the ticked items.
 *
 * @param itemIds the ticked items, each paid in full; what the amount has left over goes to the
 *     oldest items not ticked
 */
public record NewCardPayment(
        UUID fromAccountId, String amount, LocalDate date, List<UUID> itemIds, String note) {

    public NewCardPayment {
        itemIds = itemIds == null ? List.of() : List.copyOf(itemIds);
    }

    /** Redacted: the amount is somebody's money and the note is whatever they typed. */
    @Override
    public String toString() {
        return "NewCardPayment[items=" + itemIds.size() + "]";
    }
}
