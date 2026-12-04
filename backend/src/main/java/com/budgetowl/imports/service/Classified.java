package com.budgetowl.imports.service;

import com.budgetowl.imports.domain.ReadRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One row of a file, set against the ledger as it is now.
 *
 * @param externalId the row's tier-1 identity, for a row that could be imported
 * @param resembles for a suspected duplicate, the ledger row it looks like; for an exact duplicate,
 *     the row that already carries its identity
 * @param resemblesDate that row's date
 * @param likelyMatch for a suspected duplicate, what "Same one?" asks about (rule 13), or null
 * @param card for a row that may be a card payment, what the review asks about it (rule 13), or
 *     null
 */
public record Classified(
        ReadRow row,
        Classification classification,
        String externalId,
        UUID resembles,
        LocalDate resemblesDate,
        LikelyMatch likelyMatch,
        CardQuestion card) {

    /** A row with neither question. */
    public Classified(
            ReadRow row,
            Classification classification,
            String externalId,
            UUID resembles,
            LocalDate resemblesDate) {
        this(row, classification, externalId, resembles, resemblesDate, null, null);
    }

    /** What a row is to this import. */
    public enum Classification {
        /** Not in the ledger: imported. */
        NEW,
        /** Looks like a row already in the account: excluded unless the person includes it. */
        SUSPECTED,
        /** Already imported (tier 1): counted and listed, never written, never overridable. */
        DUPLICATE,
        /** Could not be read. */
        UNREADABLE,
        /** Moves no money: counted, never imported. */
        ZERO
    }

    /**
     * The recorded row a suspected duplicate may be the same as.
     *
     * @param adoptable what "Same one" would take from the bank's line
     * @param sameOffered false when the recorded row already carries a bank identity or was written
     *     by an import: it stays a suspected duplicate that asks only New one or Skip
     */
    public record LikelyMatch(
            UUID transactionId,
            LocalDate date,
            String payeeName,
            BigDecimal amount,
            Adoptable adoptable,
            boolean sameOffered) {

        @Override
        public String toString() {
            return "LikelyMatch[" + transactionId + "]";
        }
    }

    /**
     * What "Same one" takes from the bank's line besides its identity and {@code CLEARED}.
     *
     * @param date whether the bank's date replaces the row's: false for a transfer leg, a paid or
     *     part-paid card item, an allocated card payment, a row in an envelope or a reconciled one
     * @param payee whether the bank's payee text is taken: only when the row has no payee and is
     *     not a transfer leg (a transfer has none)
     */
    public record Adoptable(boolean date, boolean payee) {}

    /** Why a card was suggested. */
    public enum CardWhy {
        RULE,
        LAST_FOUR,
        ISSUER
    }

    /** Which side of the payment the statement is. */
    public enum CardSide {
        /** An outgoing line in a bank account: which card did it pay? */
        BANK,
        /** An incoming line on a card: is it the payment another account recorded? */
        CARD
    }

    /** The recorded row on the other side that a payment would be paired with. */
    public record PairWith(UUID transactionId, LocalDate date, UUID accountId, String accountName) {

        @Override
        public String toString() {
            return "PairWith[" + transactionId + "]";
        }
    }

    /** One card the person may choose, and the card's own recorded row of this payment, if any. */
    public record CardChoice(UUID accountId, String name, String lastFour, PairWith pairWith) {

        @Override
        public String toString() {
            return "CardChoice[" + accountId + "]";
        }
    }

    /**
     * The question a row of a statement asks about cards (rule 13, #65).
     *
     * @param suggested the card pre-selected, or null to choose; never applied unseen
     * @param why what suggested it, or what recognised the line when nothing is suggested
     * @param cards the open cards in the row's currency, for {@link CardSide#BANK}
     * @param pairWith for {@link CardSide#CARD}, the other account's row the line may be the same
     *     payment as
     */
    public record CardQuestion(
            CardSide side, UUID suggested, CardWhy why, List<CardChoice> cards, PairWith pairWith) {

        public CardQuestion {
            cards = cards == null ? List.of() : List.copyOf(cards);
        }

        /** The choice for a card, if the preview offered it. */
        public CardChoice choice(UUID accountId) {
            return cards.stream()
                    .filter(choice -> choice.accountId().equals(accountId))
                    .findFirst()
                    .orElse(null);
        }

        @Override
        public String toString() {
            return "CardQuestion[" + side + "]";
        }
    }

    /** A statement row: printed as its number and classification only. */
    @Override
    public String toString() {
        return "Classified[record=" + row.record() + ", " + classification + "]";
    }
}
