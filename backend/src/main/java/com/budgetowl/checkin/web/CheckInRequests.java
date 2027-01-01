package com.budgetowl.checkin.web;

import com.budgetowl.checkin.domain.AnswerChoice;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Request bodies for the check-in. <b>Entities are never request bodies.</b>
 *
 * <p><b>No household id, no user and no free text anywhere</b> in this API: the first two come from
 * the caller's verified membership (ADR-0017), and there is nothing a person types. Unknown
 * properties are refused ({@code FAIL_ON_UNKNOWN_PROPERTIES}), so sending any of them is a {@code
 * 400}. The only amount is the allocation, a string (ADR-0006), and it must equal the server's
 * surplus.
 *
 * <p>Every {@code toString} is redacted: Spring MVC logs the deserialized body at {@code DEBUG}.
 */
public final class CheckInRequests {

    /** Unsigned, at most four decimal places. The currency's own scale is checked in service. */
    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private CheckInRequests() {}

    /**
     * One answer. Which fields a choice takes is the item's kind's; anything else is refused.
     *
     * @param version absent to create, the answer's own version to replace
     * @param accountId optional (#88, #89), for the surplus answer only: the account the surplus
     *     comes out of. Resolved through the household and re-checked when the check-in completes,
     *     which records the surplus there; absent records the payment or contribution alone, as
     *     before. Anything but a debt or goal allocation refuses it
     * @param paidFromAccountId optional (#115), an overdue bill marked paid only: Finish records
     *     the payment from this account (a bill's "Paid from"). Never with {@code transactionId}
     * @param transactionId optional (#115), an overdue bill marked paid only: Finish links this
     *     existing transaction, which nothing may own by then. Never with {@code paidFromAccountId}
     * @param requireTransaction optional (#115), a client's opt-in: a MARK_PAID with neither field
     *     is {@code 422 bill-paid-needs-transaction}. Absent, the bare MARK_PAID older clients send
     *     is still accepted
     */
    public record AnswerRequest(
            @NotNull AnswerChoice choice,
            UUID categoryId,
            UUID billId,
            LocalDate dueDate,
            UUID goalId,
            UUID debtId,
            @Pattern(regexp = AMOUNT, message = "must be a decimal with at most 4 decimal places")
                    String amount,
            Boolean remember,
            Boolean recordDebtPayment,
            @PositiveOrZero Long version,
            UUID accountId,
            UUID paidFromAccountId,
            UUID transactionId,
            Boolean requireTransaction,
            /**
             * #212: a saving-up item's Set aside, the account the money comes from. The same as
             * {@code accountId}; send one of them.
             */
            UUID fromAccountId) {

        @AssertTrue(message = "send accountId or fromAccountId, not both")
        boolean isOneAccount() {
            return accountId == null || fromAccountId == null;
        }

        /** The account an answer names, under either name. */
        public UUID account() {
            return accountId != null ? accountId : fromAccountId;
        }

        @Override
        public String toString() {
            return "AnswerRequest[choice=" + choice + "]";
        }
    }

    /**
     * Finish. {@code version} and {@code basis} are what the person last saw: the version proves
     * they saw every answer, the basis that the week has not moved underneath them. {@code today}
     * is the device's own date, the day a bill marked paid is recorded on; optional, so a client
     * from before it still completes, dated by the server (weekly-check-in.md, Departures).
     */
    public record CompleteRequest(
            @NotNull @PositiveOrZero Long version,
            @NotNull
                    @Pattern(
                            regexp = "^[0-9a-f]{64}$",
                            message = "must be a basis this server issued")
                    String basis,
            LocalDate today) {

        @Override
        public String toString() {
            return "CompleteRequest[version=" + version + "]";
        }
    }
}
