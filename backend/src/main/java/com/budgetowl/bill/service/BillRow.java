package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.common.schedule.Recurrence;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * What the month's bill figures read from a bill, as a value.
 *
 * <p>A record rather than the {@link Bill} entity (ADR-0061): an edit made to a copy of this can
 * never be flushed into a live row by dirty checking, which is what lets the planner overlay
 * changes on the real plan and run the same compute.
 */
public record BillRow(
        UUID id,
        String name,
        UUID categoryId,
        Recurrence recurrence,
        boolean active,
        LocalDate startDate,
        LocalDate endDate,
        UUID paidFromAccountId,
        String payUrl,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public static BillRow of(Bill bill) {
        return new BillRow(
                bill.id(),
                bill.name(),
                bill.categoryId().orElse(null),
                bill.recurrence(),
                bill.isActive(),
                bill.startDate().orElse(null),
                bill.endDate().orElse(null),
                bill.paidFromAccountId().orElse(null),
                bill.payUrl().orElse(null),
                bill.createdAt(),
                bill.updatedAt(),
                bill.version());
    }

    /** The same bill ending on {@code last}. */
    public BillRow endingOn(LocalDate last) {
        return new BillRow(
                id,
                name,
                categoryId,
                recurrence,
                active,
                startDate,
                last,
                paidFromAccountId,
                payUrl,
                createdAt,
                updatedAt,
                version);
    }

    /**
     * The dates the schedule puts in {@code period}, none of them before the start date or after
     * the end date.
     */
    public List<LocalDate> datesIn(YearMonth period) {
        return Bill.datesIn(recurrence, startDate, endDate, period);
    }

    public boolean beforeStart(LocalDate date) {
        return startDate != null && date.isBefore(startDate);
    }

    /** Whether {@code date} is after the end date: a row recorded there is kept, and marked. */
    public boolean afterEnd(LocalDate date) {
        return endDate != null && date.isAfter(endDate);
    }

    /** Whether the end date has gone by {@code today} (#85): derived, never stored. */
    public boolean endedBy(LocalDate today) {
        return endDate != null && endDate.isBefore(today);
    }
}
