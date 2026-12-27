package com.budgetowl.card.service;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * <b>Pay a card</b>: one account's money into one to five cards, on one date.
 *
 * @param cards each card and what it is paid; each pays its unpaid items oldest first
 * @param origin the import line this pays, or null for a payment somebody made (docs/features/
 *     file-import.md rule 13)
 */
public record NewLumpSum(
        UUID fromAccountId,
        LocalDate date,
        String note,
        List<Line> cards,
        Origin origin,
        List<String> bankMatchTokens) {

    public NewLumpSum {
        cards = cards == null ? List.of() : List.copyOf(cards);
        bankMatchTokens = bankMatchTokens == null ? List.of() : List.copyOf(bankMatchTokens);
    }

    /** A payment an import writes, which uses no bank row. */
    public NewLumpSum(
            UUID fromAccountId, LocalDate date, String note, List<Line> cards, Origin origin) {
        this(fromAccountId, date, note, cards, origin, null);
    }

    /** A payment somebody made. */
    public NewLumpSum(UUID fromAccountId, LocalDate date, String note, List<Line> cards) {
        this(fromAccountId, date, note, cards, null, null);
    }

    /**
     * The import that writes this payment and the bank line it is: one card's transfer carries the
     * line's {@code external_id} on its leaving leg; a lump sum over several cards stores it on the
     * group (the legs cannot share one, it is unique).
     */
    public record Origin(UUID batchId, String externalId) {

        @Override
        public String toString() {
            return "Origin[batchId=" + batchId + "]";
        }
    }

    /**
     * One card's share, an amount string (ADR-0006), and whether it counts toward the month's
     * planned extra (#172).
     *
     * @param plannedExtraId the planned extra it counts toward, or null
     * @param plannedExtraPart how much of it counts, a decimal string; null for what is left of the
     *     planned extra, capped at the payment
     * @param countExtra {@code false}: the sheet offered the planned extra and the person left it
     *     off, so Needs you never asks about this payment. Null: nothing was said, as before
     */
    public record Line(
            UUID accountId,
            String amount,
            UUID plannedExtraId,
            String plannedExtraPart,
            Boolean countExtra) {

        /** A share that says nothing about a planned extra. */
        public Line(UUID accountId, String amount) {
            this(accountId, amount, null, null, null);
        }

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
