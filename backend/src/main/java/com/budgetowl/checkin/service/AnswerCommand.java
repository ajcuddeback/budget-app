package com.budgetowl.checkin.service;

import com.budgetowl.checkin.domain.AnswerChoice;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One answer as a member gave it. Every id is a lookup key, resolved by the service among what it
 * derived for this household's week; none is evidence of ownership.
 *
 * @param version absent to create, the answer's own version to replace
 * @param accountId the account a surplus comes out of (#88, #89), or null
 * @param paidFromAccountId for an overdue bill marked paid (#115): record the payment from this
 *     account at Finish, as a bill's "Paid from" does
 * @param transactionId for an overdue bill marked paid (#115): link this existing transaction at
 *     Finish. Stored as the answer's {@code linked_transaction_id}; never with {@code
 *     paidFromAccountId}
 * @param requireTransaction the client's opt-in: a bare MARK_PAID is refused at save
 */
public record AnswerCommand(
        AnswerChoice choice,
        UUID categoryId,
        UUID billId,
        LocalDate dueDate,
        UUID goalId,
        UUID debtId,
        String amount,
        Boolean remember,
        Boolean recordDebtPayment,
        Long version,
        UUID accountId,
        UUID paidFromAccountId,
        UUID transactionId,
        Boolean requireTransaction) {

    /** An answer from a client that predates the paid-how fields. */
    public AnswerCommand(
            AnswerChoice choice,
            UUID categoryId,
            UUID billId,
            LocalDate dueDate,
            UUID goalId,
            UUID debtId,
            String amount,
            Boolean remember,
            Boolean recordDebtPayment,
            Long version,
            UUID accountId) {
        this(
                choice,
                categoryId,
                billId,
                dueDate,
                goalId,
                debtId,
                amount,
                remember,
                recordDebtPayment,
                version,
                accountId,
                null,
                null,
                null);
    }

    boolean requiresTransaction() {
        return Boolean.TRUE.equals(requireTransaction);
    }

    boolean remembers() {
        return Boolean.TRUE.equals(remember);
    }

    boolean recordsDebtPayment() {
        return Boolean.TRUE.equals(recordDebtPayment);
    }

    /** Redacted: an amount and the ids it moves between. */
    @Override
    public String toString() {
        return "AnswerCommand[choice=" + choice + ", version=" + version + "]";
    }
}
