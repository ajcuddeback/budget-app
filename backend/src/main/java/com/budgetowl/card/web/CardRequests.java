package com.budgetowl.card.web;

import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.CardService;
import jakarta.validation.Valid;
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
            @Size(max = 500) String note,
            @Size(max = 2) List<@NotBlank @Size(max = 200) String> bankMatchTokens,
            Boolean bankRowsDeclined) {

        @Override
        public String toString() {
            return "PayCardRequest[redacted]";
        }
    }

    /**
     * <b>Pay a card</b>: one account's money into one to five cards on one date.
     *
     * @param cards each distinct card and what it is paid; the service refuses a repeat
     */
    public record PayCardsRequest(
            @NotNull UUID fromAccountId,
            @NotNull LocalDate date,
            @Size(max = 500) String note,
            @NotNull @Size(min = 1, max = CardPaymentService.MAXIMUM_CARDS)
                    List<@NotNull @Valid CardAmountRequest> cards,
            @Size(max = 2 * CardPaymentService.MAXIMUM_CARDS)
                    List<@NotBlank @Size(max = 200) String> bankMatchTokens,
            Boolean bankRowsDeclined) {

        @Override
        public String toString() {
            return "PayCardsRequest[redacted]";
        }
    }

    /**
     * One card's share of a lump sum. The three planned extra fields are optional (#172): without
     * them the payment is recorded as before.
     *
     * @param plannedExtraId the planned extra this payment counts toward
     * @param plannedExtraPart how much of it; absent for what is left, capped at the payment
     * @param countExtra {@code false} when the sheet offered the planned extra and it was left off,
     *     so Needs you does not ask about this payment
     */
    public record CardAmountRequest(
            @NotNull UUID accountId,
            @NotBlank @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            UUID plannedExtraId,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String plannedExtraPart,
            Boolean countExtra) {

        @Override
        public String toString() {
            return "CardAmountRequest[accountId=" + accountId + "]";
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
