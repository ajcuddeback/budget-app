package com.budgetowl.income.service;

import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.income.domain.IncomeSource;
import com.budgetowl.income.domain.SourceOfTruth;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * What the month's income figures read from a source, as a value rather than the entity (see {@code
 * BillRow}, ADR-0061).
 */
public record IncomeSourceRow(
        UUID id,
        String name,
        Recurrence recurrence,
        UUID accountId,
        SourceOfTruth sourceOfTruth,
        boolean active,
        LocalDate startDate,
        LocalDate endDate,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public static IncomeSourceRow of(IncomeSource source) {
        return new IncomeSourceRow(
                source.id(),
                source.name(),
                source.recurrence(),
                source.accountId().orElse(null),
                source.sourceOfTruth(),
                source.isActive(),
                source.startDate().orElse(null),
                source.endDate().orElse(null),
                source.createdAt(),
                source.updatedAt(),
                source.version());
    }

    /** A one-time source's date is its own start: a start date never hides it (#104). */
    private boolean ignoresStart() {
        return recurrence.kind() == ScheduleKind.ONE_TIME;
    }

    /**
     * The paychecks the schedule puts in {@code period}, within the start and end dates. A source
     * retired with no end date projects none.
     */
    public List<LocalDate> payDatesIn(YearMonth period) {
        if (!active && endDate == null) {
            return List.of();
        }
        return recurrence.datesIn(period).stream()
                .filter(date -> ignoresStart() || startDate == null || !date.isBefore(startDate))
                .filter(date -> endDate == null || !date.isAfter(endDate))
                .toList();
    }
}
