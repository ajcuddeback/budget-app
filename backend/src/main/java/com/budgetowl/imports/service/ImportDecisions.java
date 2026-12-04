package com.budgetowl.imports.service;

import java.util.List;
import java.util.UUID;

/**
 * What the person answered in the review, beyond the old per-row include flag (docs/features/
 * file-import.md rule 13, ADR-0059). Plain service types: the web layer maps its request DTOs onto
 * them, and nothing here carries a transaction id — what an answer acts on is re-derived on commit.
 */
public final class ImportDecisions {

    private ImportDecisions() {}

    /** "Same one?" */
    public enum Same {
        SAME,
        NEW,
        SKIP
    }

    /** What a card payment in the statement is. */
    public enum CardKind {
        CARD,
        SPLIT,
        NOT_CARD,
        PAIR
    }

    /** One card's share of a split, an amount string (ADR-0006). */
    public record CardPart(UUID cardAccountId, String amount) {

        @Override
        public String toString() {
            return "CardPart[cardAccountId=" + cardAccountId + "]";
        }
    }

    /** A row's "Same one?" answer. */
    public record RowAnswer(int row, Same answer) {}

    /** A row's card answer. */
    public record RowCard(int row, CardKind kind, UUID cardAccountId, List<CardPart> parts) {

        public RowCard {
            parts = parts == null ? List.of() : List.copyOf(parts);
        }

        @Override
        public String toString() {
            return "RowCard[row=" + row + ", kind=" + kind + "]";
        }
    }
}
