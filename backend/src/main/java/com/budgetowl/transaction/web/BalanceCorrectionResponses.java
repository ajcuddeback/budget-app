package com.budgetowl.transaction.web;

import com.budgetowl.transaction.service.BalanceCorrection;
import com.budgetowl.transaction.web.TransactionResponses.TransactionResponse;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Response body for Correct balance. The entity never appears in one. */
public final class BalanceCorrectionResponses {

    private BalanceCorrectionResponses() {}

    /**
     * Every figure the form shows; the client does no arithmetic.
     *
     * @param balanceAsOf what Nightjar Budget held at the end of {@code asOf}
     * @param statedBalance the bank's figure
     * @param difference the correction; zero from a preview of a balance that already matches
     * @param balance today's balance once the correction is recorded
     * @param laterEntries whether rows dated after {@code asOf} exist (they still count)
     * @param transaction the row written; absent from a preview
     */
    public record BalanceCorrectionResponse(
            String currency,
            LocalDate asOf,
            BigDecimal balanceAsOf,
            BigDecimal statedBalance,
            BigDecimal difference,
            BigDecimal balance,
            boolean laterEntries,
            TransactionResponse transaction) {

        static BalanceCorrectionResponse of(BalanceCorrection result) {
            return new BalanceCorrectionResponse(
                    result.currency().getCurrencyCode(),
                    result.asOf(),
                    result.balanceAsOf().amount(),
                    result.stated().amount(),
                    result.difference().amount(),
                    result.balance().amount(),
                    result.laterEntries(),
                    result.transaction() == null
                            ? null
                            : TransactionResponse.of(result.transaction()));
        }

        /** Redacted: every figure is somebody's balance. */
        @Override
        public String toString() {
            return "BalanceCorrectionResponse[asOf=" + asOf + "]";
        }
    }
}
