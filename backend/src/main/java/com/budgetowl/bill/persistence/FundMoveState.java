package com.budgetowl.bill.persistence;

import java.util.Objects;
import java.util.UUID;

/**
 * A bill date's move back from savings (ADR-0093), read as values rather than as the {@code
 * BillOccurrence} entity: {@link BillOccurrenceRepository#findFundMoves}. An entity query hands
 * back the instance this transaction already read, in the state it was first read in, so a move
 * committed since would be invisible to a check made under the bill's lock (the review of 843b446d,
 * L2).
 *
 * @param occurrenceId the bill date
 * @param moveTransactionId the move's leg arriving in the paid-from account, or null for none
 * @param recorded true when the occurrence recorded the move, false when it linked the bank's
 */
public record FundMoveState(UUID occurrenceId, UUID moveTransactionId, boolean recorded) {

    public FundMoveState {
        Objects.requireNonNull(occurrenceId, "occurrenceId");
    }

    /**
     * Whether the occurrence recorded a move it owns, as {@code BillOccurrence#fundMoveRecorded}.
     */
    public boolean ownsAMove() {
        return recorded && moveTransactionId != null;
    }
}
