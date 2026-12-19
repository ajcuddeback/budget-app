package com.budgetowl.transaction.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Request body for Correct balance. The amount is a string, never a JSON number (ADR-0006). */
public final class BalanceCorrectionRequests {

    private static final String SIGNED_AMOUNT = "^[+-]?\\d{1,15}(\\.\\d{1,4})?$";

    private static final String SIGNED_AMOUNT_MESSAGE =
            "must be a decimal amount with at most 15 integer digits and 4 decimal places";

    private BalanceCorrectionRequests() {}

    /**
     * What the bank says, and the day it was true.
     *
     * @param statedBalance signed; negative (owed on a card) and zero are valid balances
     * @param asOf optional; today by default, and no later than tomorrow
     * @param note optional, up to 500 characters; a preview ignores it
     */
    public record BalanceCorrectionRequest(
            @NotBlank @Pattern(regexp = SIGNED_AMOUNT, message = SIGNED_AMOUNT_MESSAGE)
                    String statedBalance,
            LocalDate asOf,
            @Size(max = 500) String note) {

        /** Redacted: a balance and a note are somebody's own and must not reach a log. */
        @Override
        public String toString() {
            return "BalanceCorrectionRequest[redacted]";
        }
    }
}
