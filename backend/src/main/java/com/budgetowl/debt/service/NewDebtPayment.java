package com.budgetowl.debt.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A payment to record against a debt.
 *
 * <p><b>Writes no transaction and moves no account balance, unless {@link #recordTransaction()} is
 * true</b> (ADR-0035, amended by ADR-0045 for #88). {@link #transactionId()} names the real
 * movement when the household already recorded it; the link is evidence, not the source of truth,
 * and it is resolved through the household before anything references it.
 *
 * @param amount a decimal string (ADR-0006). Not clamped to the balance: a payment whose principal
 *     exceeds the balance takes it below zero and the screen says the debt is overpaid by that
 *     much, because clamping would hide a real error in somebody's favour
 * @param billOccurrenceId the occurrence this payment answers, where it came from marking a linked
 *     bill paid. At most one payment per occurrence, ever
 * @param paidFromAccountId which account the money came from, when the household says. <b>Not</b>
 *     the account the debt is held at. On its own it is not a ledger write (an older client's
 *     shape): nothing is recorded against that account unless {@code recordTransaction} is true
 * @param note optional, and never a log line
 * @param plannedExtraId the planned extra this payment fulfils, or null (ADR-0057). Without {@code
 *     plannedExtraPart} the part is what is left of the planned extra, capped at the payment
 * @param plannedExtraPart how much of the payment counts toward it, a decimal string; with no
 *     {@code plannedExtraId} it is refused
 * @param recordTransaction optional (#88). {@code true} also records the money-out transaction in
 *     {@code paidFromAccountId}, in the same save, and flags it as this payment's. Absent or {@code
 *     false} is the behaviour of every client before it: the payment alone. {@code true} needs a
 *     {@code paidFromAccountId} and is refused with a {@code transactionId} or a {@code
 *     billOccurrenceId}, which already say what recorded the movement
 * @param billDueDate optional (#176): the date of the debt's bill this payment answers, when its
 *     month has more than one still due. With none, the one date due is answered, and with two none
 *     is, as before
 * @param confirmSecondPayment optional (#176 review, M1): {@code true} when the person said this is
 *     another payment, although the debt's bill already recorded one that month. Without it such a
 *     payment is refused, {@code 409 debt-already-paid-this-month}
 * @param extraPayment optional (#176): {@code true} when the person said "No, it's extra" to "Is
 *     this the {date} payment?": the payment is on top of the regular one, claims no bill date and
 *     is never asked about. Absent, an older client's payment is matched to a date as before
 */
public record NewDebtPayment(
        LocalDate paidDate,
        String amount,
        UUID transactionId,
        UUID billOccurrenceId,
        UUID paidFromAccountId,
        String note,
        UUID plannedExtraId,
        String plannedExtraPart,
        Boolean recordTransaction,
        String bankMatchToken,
        LocalDate billDueDate,
        Boolean confirmSecondPayment,
        Boolean extraPayment) {

    /** A payment the person did not call extra: every caller before it. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            String plannedExtraPart,
            Boolean recordTransaction,
            String bankMatchToken,
            LocalDate billDueDate,
            Boolean confirmSecondPayment) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                plannedExtraId,
                plannedExtraPart,
                recordTransaction,
                bankMatchToken,
                billDueDate,
                confirmSecondPayment,
                null);
    }

    /** A payment the person did not have to confirm: every caller before #176's review. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            String plannedExtraPart,
            Boolean recordTransaction,
            String bankMatchToken,
            LocalDate billDueDate) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                plannedExtraId,
                plannedExtraPart,
                recordTransaction,
                bankMatchToken,
                billDueDate,
                null);
    }

    /** A payment that names no bill date: every caller before #176. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            String plannedExtraPart,
            Boolean recordTransaction,
            String bankMatchToken) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                plannedExtraId,
                plannedExtraPart,
                recordTransaction,
                bankMatchToken,
                null);
    }

    /** A payment that uses no bank row. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            String plannedExtraPart,
            Boolean recordTransaction) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                plannedExtraId,
                plannedExtraPart,
                recordTransaction,
                null);
    }

    /** A payment that records no transaction: every caller before #88. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            String plannedExtraPart) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                plannedExtraId,
                plannedExtraPart,
                null,
                null);
    }

    /** A payment that fulfils no planned extra: every caller before planned extras. */
    public NewDebtPayment(
            LocalDate paidDate,
            String amount,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note) {
        this(
                paidDate,
                amount,
                transactionId,
                billOccurrenceId,
                paidFromAccountId,
                note,
                null,
                null);
    }

    /** Redacted: the amount is a payment somebody made. */
    @Override
    public String toString() {
        return "NewDebtPayment[paidDate=" + paidDate + "]";
    }
}
