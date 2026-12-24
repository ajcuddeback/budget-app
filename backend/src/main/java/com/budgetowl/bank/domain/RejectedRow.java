package com.budgetowl.bank.domain;

import java.util.Objects;

/**
 * A bank row that was refused. Only its id and why: never its amount or text (rule 17).
 *
 * @param transactionId empty when the row has no usable id
 */
public record RejectedRow(String transactionId, Reason reason) {

    public enum Reason {
        BAD_ID,
        DUPLICATE_ID,
        BAD_AMOUNT,
        ZERO_AMOUNT,
        BAD_DATE,
        FUTURE_DATE,
        NOT_A_ROW,
        BAD_PENDING
    }

    public RejectedRow {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(reason, "reason");
    }
}
