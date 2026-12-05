package com.budgetowl.asset.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

/**
 * Request bodies for an asset's value entries (#102). <b>Entities are never request bodies.</b>
 *
 * <p>The value is a <b>string</b> (ADR-0006), shape-checked here so a malformed one is a {@code
 * validation-failed} naming the field. No household, asset or user in the body: the asset is the
 * path's lookup key, and the household and user come from the caller's verified membership. Unknown
 * properties are refused. The {@code toString} is redacted: it carries what a home is worth.
 */
public final class AssetValueRequests {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private AssetValueRequests() {}

    /**
     * A value to record.
     *
     * @param date the day it was true: no later than today, not before 1900
     * @param value not negative, in the asset's own currency
     */
    public record CreateValueEntryRequest(
            @NotNull LocalDate date,
            @NotBlank
                    @Pattern(
                            regexp = AMOUNT,
                            message = "must be a decimal with at most 4 decimal places")
                    String value) {

        @Override
        public String toString() {
            return "CreateValueEntryRequest[]";
        }
    }
}
