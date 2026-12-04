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
                bill.paidFromAccountId().orElse(null),
                bill.payUrl().orElse(null),
                bill.createdAt(),
                bill.updatedAt(),
                bill.version());
    }

    /** The dates the schedule puts in {@code period}, none of them before the start date. */
    public List<LocalDate> datesIn(YearMonth period) {
        return Bill.datesIn(recurrence, startDate, period);
    }

    public boolean beforeStart(LocalDate date) {
        return startDate != null && date.isBefore(startDate);
    }
}
