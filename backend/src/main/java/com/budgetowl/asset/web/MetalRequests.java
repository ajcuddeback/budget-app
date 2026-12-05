package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.MetalEntryKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Request bodies for a metal holding's Bought and Sold entries (#80). <b>Entities are never request
 * bodies.</b>
 *
 * <p>The quantity is a <b>string</b> (ADR-0006), shape-checked here so a malformed one is a {@code
 * validation-failed} naming the field. No household, no asset and no user in the body: the asset is
 * the path's lookup key, and the household and user come from the caller's verified membership.
 * Unknown properties are refused. The {@code toString} is redacted: it carries what is in the
 * house.
 */
public final class MetalRequests {

    /** Up to six decimals, like the holding's own quantity, so grams to the milligram fit. */
    private static final String QUANTITY = "^\\d{1,9}(\\.\\d{1,6})?$";

    /** Money, up to four decimals (ADR-0006). */
    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private MetalRequests() {}

    /**
     * An entry to record.
     *
     * @param date the day it happened: not in the future, not before 1900
     * @param quantity in the holding's unit, above zero
     * @param amount what was paid (#103), for a Bought only, optional; a sale is recorded with Sell
     * @param fromAccountId the account the payment left ("From"), optional; needs {@code amount}
     */
    public record CreateMetalEntryRequest(
            @NotNull MetalEntryKind kind,
            @NotNull LocalDate date,
            @NotBlank
                    @Pattern(
                            regexp = QUANTITY,
                            message = "must be a decimal with at most 6 decimal places")
                    String quantity,
            @Pattern(regexp = AMOUNT, message = "must be a decimal with at most 4 decimal places")
                    String amount,
            UUID fromAccountId) {

        @Override
        public String toString() {
            return "CreateMetalEntryRequest[kind=" + kind + "]";
        }
    }

    /**
     * What was paid for the entry a holding was created with (#103). An amount only: no account and
     * no transaction, because the money left long ago.
     */
    public record PriceOpeningEntryRequest(
            @NotBlank
                    @Pattern(
                            regexp = AMOUNT,
                            message = "must be a decimal with at most 4 decimal places")
                    String amount) {

        @Override
        public String toString() {
            return "PriceOpeningEntryRequest[]";
        }
    }
}
