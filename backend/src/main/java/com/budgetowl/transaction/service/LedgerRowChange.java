package com.budgetowl.transaction.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What the ledger tells whoever filed a row when a person edits or deletes it by hand (#161).
 * Published synchronously, inside the edit's own database transaction, so a listener may refuse the
 * edit by throwing and may write what follows from it in the same commit. Ids and dates only.
 *
 * <p>Money moved to an investment listens: the investment is locked before the row's account (its
 * lock order, ADR-0079), a row cannot change direction while filed, and what the move did to the
 * investment's value follows the row's new amount and date, or goes with it.
 *
 * <p><b>So do bills, debt payments, paychecks and goals (#176).</b> A row one of them recorded or
 * was paid by takes it along: the occurrence's paid amount, the payment on the debt, the paycheck's
 * received amount and a withdrawal's deposit follow the row's new amount and date. Each refuses
 * only what it cannot follow ({@link #directionKept()}, and a debt payment's planned extra month).
 */
public sealed interface LedgerRowChange {

    UUID householdId();

    UUID transactionId();

    /** An edit or a delete is about to take its locks. */
    record Touching(UUID householdId, UUID transactionId) implements LedgerRowChange {}

    /**
     * An edit has been applied to {@code row} in memory and is about to be saved.
     *
     * @param row the row as it will be saved
     */
    record Amended(
            UUID householdId,
            UUID transactionId,
            Transaction row,
            LocalDate previousDate,
            BigDecimal previousAmount)
            implements LedgerRowChange {

        @Override
        public String toString() {
            return "Amended[transactionId=" + transactionId + "]";
        }
    }

    /** The row is about to be deleted, with its locks held. */
    record Deleting(UUID householdId, UUID transactionId) implements LedgerRowChange {}

    /**
     * The refusal a follower gives a row moved into the future (#176 review, M4): a bill paid, or a
     * debt paid down, on a day that has not come anywhere on Earth is not a payment, and a debt's
     * estimate would assume every minimum up to it.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code date}, reason {@code
     *     plan-row-future}
     */
    static void requireNotInTheFuture(LocalDate date, java.time.Instant now) {
        if (date.isAfter(com.budgetowl.common.HouseholdDay.latestToday(now))) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this row is a payment in the plan; it cannot be dated in the future",
                    java.util.Map.of("field", "date", "reason", "plan-row-future"));
        }
    }

    /**
     * The one refusal a follower gives a row that would change direction: money out that paid a
     * bill or a debt, or money in that was a paycheck or a withdrawal, stays so.
     */
    static InvalidRequestException directionKept() {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "this row is a payment in the plan; it keeps its direction",
                java.util.Map.of("field", "amount", "reason", "plan-row-direction"));
    }
}
