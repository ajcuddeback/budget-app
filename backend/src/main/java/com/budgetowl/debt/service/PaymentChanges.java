package com.budgetowl.debt.service;

import com.budgetowl.common.Change;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A correction to a payment somebody recorded.
 *
 * <p><b>The interest is not recomputed.</b> Correcting a mistyped figure is the household saying
 * what they paid, not that the rate was different — so the stored interest stands, the principal
 * takes the difference, and the split still reconciles exactly. Recomputing it against today's APR
 * would rewrite history to agree with the present, which is the one thing an audit trail must not
 * do (ADR-0035).
 *
 * <p>A household editing its own payment record is not an attack; it is the feature.
 *
 * @param transactionId three-way: unchanged, cleared, or linked to a transaction this household
 *     owns. Clearing it is how somebody undoes a wrong link without deleting the payment
 * @param paidFromAccountId three-way, the same way. Correcting which account the money came from is
 *     a correction to the record and moves no balance anywhere
 * @param plannedExtraId three-way: unchanged, cleared (which clears the part too), or the planned
 *     extra this payment now fulfils (ADR-0057)
 * @param plannedExtraPart three-way: unchanged, cleared (which clears the link too), or how much of
 *     the payment counts toward the planned extra
 * @param confirmSecondPayment the person said this is another payment, after a {@code 409
 *     debt-already-paid-this-month} for the date it is moved to (M1)
 */
public record PaymentChanges(
        LocalDate paidDate,
        String amount,
        Change<UUID> transactionId,
        Change<UUID> paidFromAccountId,
        Change<String> note,
        Change<UUID> plannedExtraId,
        Change<String> plannedExtraPart,
        long version,
        boolean confirmSecondPayment) {

    /** Redacted — see {@code NewDebtPayment}. */
    @Override
    public String toString() {
        return "PaymentChanges[version=" + version + "]";
    }
}
