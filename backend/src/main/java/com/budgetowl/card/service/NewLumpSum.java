package com.budgetowl.card.service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * <b>Pay a card</b>: one account's money into one to five cards, on one date.
 *
 * @param cards each card and what it is paid; each pays its unpaid items oldest first
 */
public record NewLumpSum(UUID fromAccountId, LocalDate date, String note, List<Line> cards) {

    public NewLumpSum {
        cards = cards == null ? List.of() : List.copyOf(cards);
    }

    /** One card's share, an amount string (ADR-0006). */
    public record Line(UUID accountId, String amount) {

        @Override
        public String toString() {
            return "Line[accountId=" + accountId + "]";
        }
    }

    /** Redacted: the amounts are somebody's money and the note is whatever they typed. */
    @Override
    public String toString() {
        return "NewLumpSum[cards=" + cards.size() + "]";
    }
}
