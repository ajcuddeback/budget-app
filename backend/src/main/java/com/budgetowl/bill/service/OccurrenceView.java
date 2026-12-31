package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One occurrence as a surface sees it.
 *
 * @param recorded false for the common case: no row exists and the occurrence is {@code DUE}
 *     because that is what the schedule implies, not because anybody said so (ADR-0032)
 * @param overdue derived from {@code dueDate} and today, per request. There is no stored overdue
 *     flag, because one would need a job to stay true and would therefore eventually be false
 * @param surprising whether a paid amount is further from what was budgeted than the bill's
 *     tolerance allows. False for a bill with a fixed amount that was paid as expected, and false
 *     for anything unpaid — a bill that has not been paid cannot have been paid oddly
 * @param paidFromAccountId the account the linked transaction is in, or null — "Paid from Riverbank
 *     Checking"
 * @param recordedTransaction true when marking it paid wrote that transaction ("Paid from"), so
 *     un-paying deletes it
 * @param beforeStart a recorded occurrence dated before the bill's start date: kept and counted,
 *     because a start date never removes what somebody recorded
 * @param afterEnd a recorded occurrence dated after the bill's end date (#85): kept and counted for
 *     the same reason
 * @param version null for a projected occurrence, which has no row to be stale against
 * @param paidByCardPayment set while a card payment's auto match is what marks it paid (ADR-0058);
 *     undoing that payment returns it to unpaid. Null for everything else, and once anyone has set
 *     the status by hand
 */
public record OccurrenceView(
        UUID billId,
        LocalDate dueDate,
        Money expectedAmount,
        OccurrenceStatus status,
        Money actualAmount,
        LocalDate paidDate,
        UUID transactionId,
        UUID paidFromAccountId,
        String paidFromAccountName,
        boolean recordedTransaction,
        StatusSource statusSource,
        boolean recorded,
        boolean overdue,
        boolean surprising,
        boolean beforeStart,
        boolean afterEnd,
        Long version,
        PaidByCardPayment paidByCardPayment,
        Money fundCovered,
        UUID fundMoveTransactionId) {

    /** Every occurrence of a bill that is not saving up (ADR-0093): no fund figures. */
    public OccurrenceView(
            UUID billId,
            LocalDate dueDate,
            Money expectedAmount,
            OccurrenceStatus status,
            Money actualAmount,
            LocalDate paidDate,
            UUID transactionId,
            UUID paidFromAccountId,
            String paidFromAccountName,
            boolean recordedTransaction,
            StatusSource statusSource,
            boolean recorded,
            boolean overdue,
            boolean surprising,
            boolean beforeStart,
            boolean afterEnd,
            Long version,
            PaidByCardPayment paidByCardPayment) {
        this(
                billId,
                dueDate,
                expectedAmount,
                status,
                actualAmount,
                paidDate,
                transactionId,
                paidFromAccountId,
                paidFromAccountName,
                recordedTransaction,
                statusSource,
                recorded,
                overdue,
                surprising,
                beforeStart,
                afterEnd,
                version,
                paidByCardPayment,
                null,
                null);
    }

    /**
     * Paid, and nothing records it: no transaction behind it and not a card payment's auto match.
     * What a client shows as "Paid, no transaction" and offers to link (#115). Derived, never
     * stored.
     */
    public boolean paidWithoutTransaction() {
        return status == OccurrenceStatus.PAID
                && transactionId == null
                && paidByCardPayment == null;
    }

    /** The card payment that marked an occurrence paid: its transfer, and the day it was paid. */
    public record PaidByCardPayment(UUID transferGroupId, LocalDate date) {}

    /** Redacted — see {@code BillView}. */
    @Override
    public String toString() {
        return "OccurrenceView[dueDate=" + dueDate + ", status=" + status + "]";
    }
}
