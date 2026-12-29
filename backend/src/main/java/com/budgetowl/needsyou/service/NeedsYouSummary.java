package com.budgetowl.needsyou.service;

/**
 * How many things "Needs you" would ask, by kind (0.9.0, the redesign's API gap 2). Counts of
 * questions, never money.
 *
 * <p>Each field is the count a client gets from the read that lists that kind, so a badge built
 * from this agrees with the page it opens:
 *
 * @param billAsks {@code GET /api/bill-matches} {@code asksTotal}: "Is this your Phone bill?"
 * @param cardExtraAsks its {@code cardExtras}: "Count the extra toward the plan?" (#170)
 * @param cardPaymentAsks its {@code cardPaymentAsks}: "Is this a payment to your card?" (#176)
 * @param claimAsks its {@code claimAsks}: "Was this the payment?" (#176)
 * @param heldAsks its {@code heldAsks}: a held pay-down, "Record it?" (#176)
 * @param sameOne {@code GET /api/bank-matches} {@code totalElements}: "Same one?"
 * @param pairQuestions {@code GET /api/bank-pairs} {@code questions}: "Which account paid this?"
 * @param paidFromOutside its {@code waiting} rows in the {@code ASK} state: "Paid from an account
 *     Nightjar Budget doesn't track?"
 * @param billSuggestions {@code GET /api/bill-suggestions} {@code totalElements}: "Looks like a
 *     bill"
 * @param uncategorised {@code GET /api/transactions?uncategorised=true} {@code totalElements}: rows
 *     that need a category
 * @param total the badge: every question above counted once, and the uncategorised rows as one more
 *     when there are any ("Sort them" is one card however many rows wait)
 */
public record NeedsYouSummary(
        int billAsks,
        int cardExtraAsks,
        int cardPaymentAsks,
        int claimAsks,
        int heldAsks,
        long sameOne,
        int pairQuestions,
        int paidFromOutside,
        int billSuggestions,
        long uncategorised,
        long total) {

    /** Works out {@code total} from the kinds, so it cannot disagree with them. */
    public static NeedsYouSummary of(
            int billAsks,
            int cardExtraAsks,
            int cardPaymentAsks,
            int claimAsks,
            int heldAsks,
            long sameOne,
            int pairQuestions,
            int paidFromOutside,
            int billSuggestions,
            long uncategorised) {
        long total =
                (long) billAsks
                        + cardExtraAsks
                        + cardPaymentAsks
                        + claimAsks
                        + heldAsks
                        + sameOne
                        + pairQuestions
                        + paidFromOutside
                        + billSuggestions
                        + (uncategorised > 0 ? 1 : 0);
        return new NeedsYouSummary(
                billAsks,
                cardExtraAsks,
                cardPaymentAsks,
                claimAsks,
                heldAsks,
                sameOne,
                pairQuestions,
                paidFromOutside,
                billSuggestions,
                uncategorised,
                total);
    }
}
