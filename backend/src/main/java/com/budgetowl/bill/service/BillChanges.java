package com.budgetowl.bill.service;

import com.budgetowl.common.Change;
import com.budgetowl.common.schedule.Recurrence;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A partial update to a bill.
 *
 * <p>{@code recurrence} is replaced wholesale or not at all: the schedule's parameters only mean
 * anything together, and a patch that could set a weekday without clearing a day of month would
 * produce a bill that projects nothing and looks like one nobody set up.
 *
 * <p>{@code amountVaries} and {@code tolerance} move together for the same reason.
 *
 * @param active retiring a bill is an ordinary field change rather than its own endpoint: unlike
 *     archiving an account it closes nothing off, it only stops future projection
 * @param startDate three-way: absent leaves it, null clears it
 * @param paidFromAccountId three-way, the same
 * @param endDate three-way, the same: absent leaves it, which is what an older client's edit means,
 *     so a phone that predates end dates never drops one (#85)
 * @param effectiveFrom the first due date a change to the amount applies to (ADR-0056); null is
 *     today, which is what an older client's edit means
 */
public record BillChanges(
        String name,
        String expectedAmount,
        Recurrence recurrence,
        Change<UUID> categoryId,
        Boolean amountVaries,
        String tolerance,
        Boolean active,
        Change<LocalDate> startDate,
        Change<UUID> paidFromAccountId,
        Change<String> payUrl,
        LocalDate effectiveFrom,
        long version,
        Change<LocalDate> endDate,
        Change<BillSaveUpService.SaveUpRequest> saveUp) {

    /** An edit that leaves Save up for it as it is: every caller from before #212. */
    public BillChanges(
            String name,
            String expectedAmount,
            Recurrence recurrence,
            Change<UUID> categoryId,
            Boolean amountVaries,
            String tolerance,
            Boolean active,
            Change<LocalDate> startDate,
            Change<UUID> paidFromAccountId,
            Change<String> payUrl,
            LocalDate effectiveFrom,
            long version,
            Change<LocalDate> endDate) {
        this(
                name,
                expectedAmount,
                recurrence,
                categoryId,
                amountVaries,
                tolerance,
                active,
                startDate,
                paidFromAccountId,
                payUrl,
                effectiveFrom,
                version,
                endDate,
                Change.unchanged());
    }

    /** An edit that leaves the end date as it is: every caller from before end dates existed. */
    public BillChanges(
            String name,
            String expectedAmount,
            Recurrence recurrence,
            Change<UUID> categoryId,
            Boolean amountVaries,
            String tolerance,
            Boolean active,
            Change<LocalDate> startDate,
            Change<UUID> paidFromAccountId,
            Change<String> payUrl,
            LocalDate effectiveFrom,
            long version) {
        this(
                name,
                expectedAmount,
                recurrence,
                categoryId,
                amountVaries,
                tolerance,
                active,
                startDate,
                paidFromAccountId,
                payUrl,
                effectiveFrom,
                version,
                Change.unchanged());
    }
}
