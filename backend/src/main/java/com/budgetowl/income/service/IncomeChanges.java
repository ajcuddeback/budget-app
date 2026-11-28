package com.budgetowl.income.service;

import com.budgetowl.common.Change;
import com.budgetowl.common.schedule.Recurrence;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A partial update to an income source.
 *
 * <p>{@code recurrence} and {@code terms} are each replaced wholesale, for the reason {@code
 * BillChanges} gives. There is no {@code sourceOfTruth}: it says where the figure came from, and a
 * caller asserting that its own typed number was derived from history would make the field a lie.
 *
 * @param terms new pay terms, or null for unchanged
 * @param effectiveFrom the first pay date {@code terms} apply to; null means today. Only with terms
 * @param endDate the last day a paycheck counts, with {@code active: false}; null means today
 * @param today the client's own date, or null for the server's ({@code HouseholdDay}): what "today"
 *     means above
 */
public record IncomeChanges(
        String name,
        PayTermsText terms,
        LocalDate effectiveFrom,
        Recurrence recurrence,
        Change<UUID> accountId,
        Change<LocalDate> startDate,
        Boolean active,
        LocalDate endDate,
        LocalDate today,
        long version) {}
