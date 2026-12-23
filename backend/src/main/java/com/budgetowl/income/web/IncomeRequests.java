package com.budgetowl.income.web;

import com.budgetowl.common.Change;
import com.budgetowl.common.schedule.web.ScheduleRequest;
import com.budgetowl.income.domain.IncomeSource;
import com.budgetowl.income.domain.PayKind;
import com.budgetowl.income.service.PayTermsText;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Request bodies for the income endpoints. Entities are never request bodies.
 *
 * <p>No household id and no currency, for the reasons {@code BillRequests} gives. No {@code
 * sourceOfTruth} either: it says where a figure came from, and a caller asserting that its own
 * typed number was derived from history would make the field a lie.
 *
 * <p>Every {@code toString} is redacted: these carry somebody's salary.
 */
public final class IncomeRequests {

    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private static final String AMOUNT_MESSAGE =
            "must be a positive decimal with at most 4 decimal places";

    private static final String NOT_BLANK = ".*\\S.*";

    /** A take-home rate per hour: bounded well above any wage, so rate × hours cannot overflow. */
    private static final String RATE = "^\\d{1,6}(\\.\\d{1,4})?$";

    private static final String RATE_MESSAGE =
            "must be a decimal under 1,000,000 with at most 4 decimal places";

    /** Hours per week; the 0–168 range is checked in the service. */
    private static final String HOURS = "^\\d{1,3}(\\.\\d{1,2})?$";

    private static final String HOURS_MESSAGE =
            "must be a number of hours with at most 2 decimal places";

    private IncomeRequests() {}

    /**
     * @param payKind {@code FIXED} (the default, and all an older client sends) with {@code
     *     amount}, or {@code HOURLY} with {@code hourlyRate}, {@code minHours} and {@code maxHours}
     */
    public record CreateIncomeRequest(
            @NotBlank @Size(max = IncomeSource.NAME_MAX_LENGTH) String name,
            PayKind payKind,
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            @Pattern(regexp = RATE, message = RATE_MESSAGE) String hourlyRate,
            @Pattern(regexp = HOURS, message = HOURS_MESSAGE) String minHours,
            @Pattern(regexp = HOURS, message = HOURS_MESSAGE) String maxHours,
            @NotNull @Valid ScheduleRequest schedule,
            UUID accountId,
            LocalDate startDate) {

        public PayTermsText terms() {
            return new PayTermsText(payKind, amount, hourlyRate, minHours, maxHours);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "CreateIncomeRequest[schedule="
                    + (schedule == null ? null : schedule.kind())
                    + "]";
        }
    }

    /**
     * A partial update. A class with setters, for the reason {@code BillRequests} gives.
     *
     * <p>Pay terms move wholesale: {@code payKind} with its own fields, or {@code amount} alone for
     * a fixed amount (what an older client sends). {@code effectiveFrom} says from which pay date;
     * without it, today. {@code endDate} goes with {@code active: false}; without it, today. {@code
     * today} is the device's own date, which "today" means when it is sent ({@code HouseholdDay}).
     */
    public static final class UpdateIncomeRequest {

        @Size(max = IncomeSource.NAME_MAX_LENGTH)
        @Pattern(regexp = NOT_BLANK, flags = Pattern.Flag.DOTALL, message = "must not be blank")
        private String name;

        private PayKind payKind;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String amount;

        @Pattern(regexp = RATE, message = RATE_MESSAGE)
        private String hourlyRate;

        @Pattern(regexp = HOURS, message = HOURS_MESSAGE)
        private String minHours;

        @Pattern(regexp = HOURS, message = HOURS_MESSAGE)
        private String maxHours;

        private LocalDate effectiveFrom;

        @Valid private ScheduleRequest schedule;

        private UUID accountId;

        private boolean accountMentioned;

        private LocalDate startDate;

        private boolean startDateMentioned;

        private Boolean active;

        private LocalDate endDate;

        private LocalDate today;

        @NotNull private Long version;

        public void setName(String name) {
            this.name = name;
        }

        public void setAmount(String amount) {
            this.amount = amount;
        }

        public void setPayKind(PayKind payKind) {
            this.payKind = payKind;
        }

        public void setHourlyRate(String hourlyRate) {
            this.hourlyRate = hourlyRate;
        }

        public void setMinHours(String minHours) {
            this.minHours = minHours;
        }

        public void setMaxHours(String maxHours) {
            this.maxHours = maxHours;
        }

        public void setEffectiveFrom(LocalDate effectiveFrom) {
            this.effectiveFrom = effectiveFrom;
        }

        /** Called by Jackson only when the property is present, as {@link #setAccountId} is. */
        public void setStartDate(LocalDate startDate) {
            this.startDate = startDate;
            this.startDateMentioned = true;
        }

        public void setEndDate(LocalDate endDate) {
            this.endDate = endDate;
        }

        public void setSchedule(ScheduleRequest schedule) {
            this.schedule = schedule;
        }

        /** Called by Jackson only when the property is present — that is the whole mechanism. */
        public void setAccountId(UUID accountId) {
            this.accountId = accountId;
            this.accountMentioned = true;
        }

        public void setToday(LocalDate today) {
            this.today = today;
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

        /** The new terms, or null when none of their fields was sent. */
        public PayTermsText terms() {
            if (payKind == null
                    && amount == null
                    && hourlyRate == null
                    && minHours == null
                    && maxHours == null) {
                return null;
            }
            return new PayTermsText(payKind, amount, hourlyRate, minHours, maxHours);
        }

        public LocalDate effectiveFrom() {
            return effectiveFrom;
        }

        public Change<LocalDate> startDateChange() {
            return Change.of(startDate, startDateMentioned);
        }

        public LocalDate endDate() {
            return endDate;
        }

        public ScheduleRequest schedule() {
            return schedule;
        }

        public Boolean active() {
            return active;
        }

        public LocalDate today() {
            return today;
        }

        public Long version() {
            return version;
        }

        public Change<UUID> accountIdChange() {
            return Change.of(accountId, accountMentioned);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "UpdateIncomeRequest[version=" + version + "]";
        }
    }

    /**
     * Marks a paycheck received. No version, for the reason {@code StatusRecord} gives: it is a
     * statement about the world, and the same statement twice is the same statement.
     *
     * @param receivedAmount what arrived; absent means the plan figure
     * @param transactionId the deposit it arrived as, optionally
     * @param recordDeposit optional (#87). {@code true} records the deposit in the source's own
     *     account in the same save; {@code false} removes one this paycheck recorded; absent leaves
     *     things as an older client expects (a recorded deposit follows the amount, nothing new is
     *     written). Never together with {@code transactionId}. The account is never sent: it is the
     *     source's.
     * @param requireDeposit optional (#115), a client's opt-in to "receiving a paycheck always
     *     records or links": a receipt that would end with no deposit behind it ({@code
     *     recordDeposit} neither true nor a {@code transactionId}, and none already) is {@code 422
     *     paycheck-needs-deposit}. Absent or false keeps the bare tick older clients send.
     * @param bankMatchToken optional (rule 30): use the bank's row offered by {@code POST
     *     /api/bank-candidates} instead of recording a deposit. Sent with {@code receivedAmount},
     *     never with {@code transactionId} or {@code recordDeposit=true}
     */
    public record ReceivePaycheckRequest(
            @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String receivedAmount,
            UUID transactionId,
            Boolean recordDeposit,
            Boolean requireDeposit,
            @Size(max = 200) String bankMatchToken,
            Boolean bankRowsDeclined) {

        /** A request from a client that predates the opt-in. */
        public ReceivePaycheckRequest(
                String receivedAmount, UUID transactionId, Boolean recordDeposit) {
            this(receivedAmount, transactionId, recordDeposit, null, null, null);
        }

        /** Redacted — see the class Javadoc. */
        @Override
        public String toString() {
            return "ReceivePaycheckRequest[linked=" + (transactionId != null) + "]";
        }
    }
}
