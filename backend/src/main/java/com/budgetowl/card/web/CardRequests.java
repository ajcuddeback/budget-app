package com.budgetowl.card.web;

import com.budgetowl.card.service.CardService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Request bodies for a card's endpoints. Amounts are strings (ADR-0006). */
public final class CardRequests {

    private static final String AMOUNT = "[0-9]{1,15}(\\.[0-9]{1,4})?";

    private static final String AMOUNT_MESSAGE =
            "must be a positive decimal amount with at most 15 integer digits and 4 decimal places";

    private CardRequests() {}

    /**
     * <b>Pay from</b>.
     *
     * @param itemIds the ticked items; may be empty, when the whole amount goes to the oldest
     */
    public record PayCardRequest(
            @NotNull UUID fromAccountId,
            @NotBlank @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            @NotNull LocalDate date,
            @Size(max = CardService.MAXIMUM_ITEMS) List<@NotNull UUID> itemIds,
            @Size(max = 500) String note) {

        @Override
        public String toString() {
            return "PayCardRequest[redacted]";
        }
    }

    /** <b>Log interest</b> or <b>Log the annual fee</b>: {@code INTEREST} or {@code ANNUAL_FEE}. */
    public record CardChargeRequest(
            @NotBlank
                    @Pattern(
                            regexp = "INTEREST|ANNUAL_FEE",
                            message = "must be INTEREST or ANNUAL_FEE")
                    String kind,
            @NotBlank @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            @NotNull LocalDate date) {

        @Override
        public String toString() {
            return "CardChargeRequest[kind=" + kind + "]";
        }
    }
}
