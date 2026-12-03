package com.budgetowl.debt.web;

import com.budgetowl.common.Change;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Request bodies for the planned-extra endpoints (ADR-0057). <b>Entities are never request
 * bodies</b>, no household id appears in any, and every {@code toString} is redacted: a planned
 * extra is a statement of money somebody expects to have.
 */
public final class PlannedExtraRequests {

    /** Unsigned, at most four decimal places — the scale {@code NUMERIC(19,4)} holds. */
    private static final String AMOUNT = "^\\d{1,15}(\\.\\d{1,4})?$";

    private static final String AMOUNT_MESSAGE = "must be a decimal with at most 4 decimal places";

    private PlannedExtraRequests() {}

    /**
     * An extra to plan.
     *
     * @param debtId the debt it is for, or absent for <b>Let the plan decide</b>
     * @param month the month it is for, {@code 2026-12}: this month or a later one
     * @param amount positive, in the debt's currency, or the base currency when the plan decides
     */
    public record CreatePlannedExtraRequest(
            UUID debtId,
            @NotNull YearMonth month,
            @NotNull @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE) String amount,
            @Size(max = DebtPlannedExtra.NOTE_MAX_LENGTH) String note) {

        /** Redacted. */
        @Override
        public String toString() {
            return "CreatePlannedExtraRequest[month=" + month + "]";
        }
    }

    /**
     * A change to a planned extra.
     *
     * <p>A class with setters rather than a record, because <b>an absent field and an explicit null
     * are different instructions</b>: {@code "debtId": null} makes it Let the plan decide, and
     * leaving {@code debtId} out leaves the row where it is.
     */
    public static final class UpdatePlannedExtraRequest {

        private YearMonth month;

        @Pattern(regexp = AMOUNT, message = AMOUNT_MESSAGE)
        private String amount;

        private UUID debtId;

        private boolean debtIdMentioned;

        @Size(max = DebtPlannedExtra.NOTE_MAX_LENGTH)
        private String note;

        private boolean noteMentioned;

        @NotNull private Long version;

        public void setMonth(YearMonth month) {
            this.month = month;
        }

        public void setAmount(String amount) {
            this.amount = amount;
        }

        public void setDebtId(UUID debtId) {
            this.debtId = debtId;
            this.debtIdMentioned = true;
        }

        public void setNote(String note) {
            this.note = note;
            this.noteMentioned = true;
        }

        public void setVersion(Long version) {
            this.version = version;
        }

        public YearMonth month() {
            return month;
        }

        public String amount() {
            return amount;
        }

        public Long version() {
            return version;
        }

        public Change<UUID> debtIdChange() {
            return Change.of(debtId, debtIdMentioned);
        }

        public Change<String> noteChange() {
            if (!noteMentioned) {
                return Change.unchanged();
            }
            return note == null || note.isBlank() ? Change.cleared() : Change.setTo(note);
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "UpdatePlannedExtraRequest[version=" + version + "]";
        }
    }
}
