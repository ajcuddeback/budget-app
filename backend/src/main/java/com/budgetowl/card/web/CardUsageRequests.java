package com.budgetowl.card.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Request bodies for the household's card usage settings. */
public final class CardUsageRequests {

    private CardUsageRequests() {}

    /**
     * The three thresholds, whole percentages of a limit, each above the last; the order is checked
     * in the service, after the role, and named in the refusal.
     *
     * @param warningsOn false shows usage with no note or warning
     */
    public record ThresholdsRequest(
            @NotNull Boolean warningsOn,
            @NotNull @Min(1) @Max(98) Integer notePercent,
            @NotNull @Min(2) @Max(99) Integer warningPercent,
            @NotNull @Min(3) @Max(100) Integer highPercent) {}
}
