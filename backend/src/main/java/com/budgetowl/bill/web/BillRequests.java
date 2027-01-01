package com.budgetowl.bill.web;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.common.Change;
import com.budgetowl.common.PayUrl;
import com.budgetowl.common.PayUrls;
import com.budgetowl.common.schedule.web.ScheduleRequest;
import com.budgetowl.debt.domain.Debt;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Request bodies for the bill endpoints. Entities are never request bodies.
 *
 * <p><b>No household id</b> — it comes from the authenticated caller's verified membership
 * (ADR-0017) — and no currency: a bill is denominated in its household's base currency, and a field
 * here would be a second source for a fact the household owns.
 *
 * <p><b>Amounts are strings</b> (ADR-0006), shape-checked here so a malformed one is a {@code
 * validation-failed} naming the field rather than a {@code malformed-request} naming nothing.
 *
 * <p>Every {@code toString} is redacted: Spring MVC logs the deserialized body at {@code DEBUG},
 * and these carry what somebody pays for their home.
 */
public final class BillRequests {

    /** Unsigned: a bill is money leaving, and the direction is the table, not the sign. */
    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private static final String AMOUNT_MESSAGE =
            "must be a positive decimal with at most 4 decimal places";

    private static final String NOT_BLANK = ".*\\S.*";

    /** A percentage as a statement prints it, as {@code DebtRequests} takes it. */
    private static final String RATE = "^\\d{1,3}(\\.\\d{1,3})?$";

    private static final String RATE_MESSAGE =
            "must be a percentage under 1000 with at most 3 decimal places";

    private BillRequests() {}

    public record CreateBillRequest(
            @NotBlank @Size(max = Bill.NAME_MAX_LENGTH) String name,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String expectedAmount,
            @NotNull @Valid ScheduleRequest schedule,
            UUID categoryId,
            /**
             * Boxed, and absent means false.
             *
             * <p>Not a primitive: Jackson refuses a record whose primitive component is missing
             * from the body rather than defaulting it, so {@code boolean} here made every request
             * that left the field out a {@code malformed-request} — and most requests leave it out
             * (docs/memory/gotchas.md).
             */
            Boolean amountVaries,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String tolerance,
            /** The first day an occurrence can fall on. Optional; checked in the service. */
            LocalDate startDate,
            /** The account Mark paid preselects. Optional; resolved in the household. */
            UUID paidFromAccountId,
            /** "This bill pays off a debt": create one from the bill, or link one. Optional. */
            @Valid PaysOffDebtRequest paysOffDebt,
            /** Where it is paid. Optional; never fetched. */
            @Size(max = PayUrls.MAX_LENGTH) @PayUrl String payUrl,
            /**
             * The last day an occurrence can fall on (#85). Optional: absent, the bill goes on.
             * Checked in the service against the start date.
             */
            LocalDate endDate,
            /** "Save up for it" (#212, ADR-0093): the savings account. Optional. */
            @Valid SaveUpRequestBody saveUp) {

        /** Absent means a bill whose amount is what it says it is, which is the common case. */
        public boolean varies() {
            return Boolean.TRUE.equals(amountVaries);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "CreateBillRequest[schedule="
                    + (schedule == null ? null : schedule.kind())
                    + "]";
        }
    }

    /**
     * A partial update.
     *
     * <p>A class with setters because an absent {@code categoryId} and an explicit {@code null} are
     * different instructions.
     */
    public static final class UpdateBillRequest {

        @Size(max = Bill.NAME_MAX_LENGTH)
        @Pattern(regexp = NOT_BLANK, flags = Pattern.Flag.DOTALL, message = "must not be blank")
        private String name;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String expectedAmount;

        @Valid private ScheduleRequest schedule;

        private UUID categoryId;

        private boolean categoryMentioned;

        private Boolean amountVaries;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String tolerance;

        /** Retiring a bill: it stops projecting and keeps every period already recorded. */
        private Boolean active;

        private LocalDate startDate;

        private boolean startDateMentioned;

        /**
         * The last day an occurrence can fall on (#85). Three-way: absent leaves it, so a phone
         * that predates end dates never drops one; null removes it.
         */
        private LocalDate endDate;

        private boolean endDateMentioned;

        public void setEndDate(LocalDate endDate) {
            this.endDate = endDate;
            this.endDateMentioned = true;
        }

        public Change<LocalDate> endDateChange() {
            return Change.of(endDate, endDateMentioned);
        }

        /**
         * The first due date a change to the amount applies to (ADR-0056). Absent is today, so an
         * app that predates it never re-prices an occurrence before this one. Refused with no
         * amount change beside it, rather than silently ignored.
         */
        private LocalDate effectiveFrom;

        /** Required: optimistic locking only works if the caller says which version it read. */
        @NotNull private Long version;

        public void setEffectiveFrom(LocalDate effectiveFrom) {
            this.effectiveFrom = effectiveFrom;
        }

        public LocalDate effectiveFrom() {
            return effectiveFrom;
        }

        public void setStartDate(LocalDate startDate) {
            this.startDate = startDate;
            this.startDateMentioned = true;
        }

        public Change<LocalDate> startDateChange() {
            return Change.of(startDate, startDateMentioned);
        }

        private UUID paidFromAccountId;

        private boolean paidFromAccountIdMentioned;

        public void setPaidFromAccountId(UUID paidFromAccountId) {
            this.paidFromAccountId = paidFromAccountId;
            this.paidFromAccountIdMentioned = true;
        }

        public Change<UUID> paidFromAccountIdChange() {
            return Change.of(paidFromAccountId, paidFromAccountIdMentioned);
        }

        /**
         * "Save up for it" (#212). Three-way: absent leaves it, so an older phone's edit never
         * switches it off; null switches it off from next month.
         */
        @Valid private SaveUpRequestBody saveUp;

        private boolean saveUpMentioned;

        public void setSaveUp(SaveUpRequestBody saveUp) {
            this.saveUp = saveUp;
            this.saveUpMentioned = true;
        }

        public Change<SaveUpRequestBody> saveUpChange() {
            return Change.of(saveUp, saveUpMentioned);
        }

        @Valid private PaysOffDebtRequest paysOffDebt;

        public void setPaysOffDebt(PaysOffDebtRequest paysOffDebt) {
            this.paysOffDebt = paysOffDebt;
        }

        public PaysOffDebtRequest paysOffDebt() {
            return paysOffDebt;
        }

        @Size(max = PayUrls.MAX_LENGTH)
        @PayUrl
        private String payUrl;

        private boolean payUrlMentioned;

        public void setPayUrl(String payUrl) {
            this.payUrl = payUrl;
            this.payUrlMentioned = true;
        }

        public Change<String> payUrlChange() {
            return Change.of(payUrl, payUrlMentioned);
        }

        public void setName(String name) {
            this.name = name;
        }

        public void setExpectedAmount(String expectedAmount) {
            this.expectedAmount = expectedAmount;
        }

        public void setSchedule(ScheduleRequest schedule) {
            this.schedule = schedule;
        }

        /** Called by Jackson only when the property is present — that is the whole mechanism. */
        public void setCategoryId(UUID categoryId) {
            this.categoryId = categoryId;
            this.categoryMentioned = true;
        }

        public void setAmountVaries(Boolean amountVaries) {
            this.amountVaries = amountVaries;
        }

        public void setTolerance(String tolerance) {
            this.tolerance = tolerance;
        }

        public void setActive(Boolean active) {
            this.active = active;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public String name() {
            return name;
        }

        public String expectedAmount() {
            return expectedAmount;
        }

        public ScheduleRequest schedule() {
            return schedule;
        }

        public Boolean amountVaries() {
            return amountVaries;
        }

        public String tolerance() {
            return tolerance;
        }

        public Boolean active() {
            return active;
        }

        public Long version() {
            return version;
        }

        public Change<UUID> categoryIdChange() {
            return Change.of(categoryId, categoryMentioned);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "UpdateBillRequest[version=" + version + "]";
        }
    }

    /**
     * "Save up for it" (#212): the savings account, and what is already in it for this bill.
     *
     * @param alreadySaved optional, an unsigned amount; capped at the bill and the account's
     *     unclaimed balance in the service
     */
    public record SaveUpRequestBody(
            @NotNull UUID accountId,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String alreadySaved) {

        @Override
        public String toString() {
            return "SaveUpRequestBody[accountId=" + accountId + "]";
        }
    }

    /**
     * A set-aside (#212): {@code {date, amount, fromAccountId}} records it, {@code {date,
     * transactionId}} links the bank's money-in row in the savings account.
     */
    public record SetAsideRequest(
            LocalDate date,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            UUID fromAccountId,
            UUID transactionId,
            LocalDate today) {

        @AssertTrue(message = "send fromAccountId and amount, or transactionId alone")
        boolean isOneWay() {
            return transactionId == null
                    ? fromAccountId != null && amount != null
                    : fromAccountId == null && amount == null;
        }

        @Override
        public String toString() {
            return "SetAsideRequest[linked=" + (transactionId != null) + "]";
        }
    }

    /** The move back from savings, later (#212): {@code {}} records it, or links the bank's. */
    public record MoveFromSavingsRequest(UUID transactionId) {

        @Override
        public String toString() {
            return "MoveFromSavingsRequest[linked=" + (transactionId != null) + "]";
        }
    }

    /**
     * "This bill pays off a debt": exactly one of {@code debtId} (link one) and {@code create}
     * (make one from the bill), checked in the service where both are visible.
     */
    public record PaysOffDebtRequest(UUID debtId, @Valid DebtFromBillRequest create) {

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "PaysOffDebtRequest[link=" + (debtId != null) + "]";
        }
    }

    /**
     * The debt a bill creates. Its minimum is the bill's amount and its currency the household's,
     * so neither is here; the household adds the type, the balance with its date, and the rate.
     *
     * @param name optional: absent takes the bill's
     */
    public record DebtFromBillRequest(
            @Size(max = Debt.NAME_MAX_LENGTH)
                    @Pattern(
                            regexp = NOT_BLANK,
                            flags = Pattern.Flag.DOTALL,
                            message = "must not be blank")
                    String name,
            @NotBlank @Size(max = 40) String type,
            @Size(max = Debt.SERVICER_MAX_LENGTH) String servicer,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String balance,
            @NotNull LocalDate balanceDate,
            @NotNull @Pattern(regexp = RATE, message = RATE_MESSAGE) String apr) {

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "DebtFromBillRequest[type=" + type + "]";
        }
    }

    /**
     * What a household is recording about one occurrence.
     *
     * <p><b>No version</b>: see {@code StatusRecord}. {@code actualAmount} and {@code paidDate}
     * belong to {@code PAID} and are both optional there — the one-tap case is "I paid it", which
     * means what was budgeted, today.
     *
     * <p>{@code today} is the device's own date, so that "today" is the household's and not the
     * server's UTC one. Optional: without it the server's date is used. It must be today somewhere
     * on Earth ({@code HouseholdDay}).
     *
     * <p>{@code paidFromAccountId} is optional and belongs to {@code PAID}: "Paid from" records the
     * spending transaction in that account in the same save. Absent, whatever is already linked
     * stays linked — an older client re-stating a payment never orphans its transaction.
     *
     * <p>{@code transactionId} (#115) is the other way to mark paid with something behind it: "Use
     * a transaction already recorded". It links an existing transaction nothing owns, under the
     * rules of {@code POST /api/transactions/{id}/plan-link}, and the amount and date are the
     * transaction's own, so it cannot be sent with {@code actualAmount}, {@code paidDate} or {@code
     * paidFromAccountId} (a payment is recorded or linked, not both). {@code PAID} only.
     *
     * <p>{@code requireTransaction} is a client's opt-in to "marking paid always records or links":
     * a {@code PAID} that would leave the occurrence with no transaction is {@code 422
     * bill-paid-needs-transaction}. Absent or false, the server behaves as it always did and takes
     * the bare tick, so a phone a release behind keeps working.
     *
     * <p>{@code bankMatchToken} (rule 30) uses the bank's row offered by {@code POST
     * /api/bank-candidates} instead of recording one. It is sent with {@code paidFromAccountId} and
     * {@code actualAmount}, which the server checks the row against; the occurrence then takes the
     * row's own date.
     *
     * <p>{@code recordDebtPayment} (#127) also records a payment on the debt this bill pays off,
     * for {@code PAID} on a bill whose debt is in the plan, as the plan-link attach's field of the
     * same name does. The debt is the bill's, never named here. It needs {@code paidFromAccountId}
     * or {@code transactionId} (or an occurrence this payment already recorded), because the
     * payment names the transaction behind it so that un-paying takes back exactly that one. Absent
     * or false, nothing about the occurrence {@code PUT} changes.
     *
     * <p>{@code secondDebtPayment} (0.8.3), with {@code transactionId} or {@code bankMatchToken}
     * and {@code recordDebtPayment}: the person ticked the debt box past "already logged", so the
     * payment is recorded even though one on the loan already answers this real payment, as the
     * plan-link attach's field of the same name does. Absent or false, a link the rule finds
     * already paid down logs nothing and answers {@code debtPaymentSkipped: ALREADY_LOGGED}.
     */
    public record RecordStatusRequest(
            @NotNull OccurrenceStatus status,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String actualAmount,
            LocalDate paidDate,
            LocalDate today,
            UUID paidFromAccountId,
            UUID transactionId,
            Boolean requireTransaction,
            Boolean recordDebtPayment,
            @Size(max = 200) String bankMatchToken,
            Boolean bankRowsDeclined,
            Boolean secondDebtPayment,
            /**
             * #212: "Also move from Savings" on a saving-up bill paid from another account. Absent
             * (an older client) moves nothing.
             */
            Boolean moveFromSavings) {

        boolean movesFromSavings() {
            return Boolean.TRUE.equals(moveFromSavings);
        }

        @AssertTrue(
                message =
                        "bankMatchToken is for a payment, with paidFromAccountId and actualAmount,"
                                + " and without transactionId")
        boolean isBankMatchComplete() {
            return bankMatchToken == null
                    || (status == OccurrenceStatus.PAID
                            && transactionId == null
                            && paidFromAccountId != null
                            && actualAmount != null);
        }

        boolean recordsDebtPayment() {
            return Boolean.TRUE.equals(recordDebtPayment);
        }

        /** The box ticked past "already logged" (0.8.3): a second payment, on purpose. */
        boolean recordsSecondDebtPayment() {
            return Boolean.TRUE.equals(secondDebtPayment);
        }

        @AssertTrue(
                message =
                        "transactionId is for a payment, and is sent alone: not with"
                                + " paidFromAccountId, actualAmount or paidDate")
        boolean isTransactionIdAlone() {
            return transactionId == null
                    || (status == OccurrenceStatus.PAID
                            && paidFromAccountId == null
                            && actualAmount == null
                            && paidDate == null);
        }

        boolean requiresTransaction() {
            return Boolean.TRUE.equals(requireTransaction);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "RecordStatusRequest[status=" + status + "]";
        }
    }
}
