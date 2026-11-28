package com.budgetowl.income.service;

import com.budgetowl.common.schedule.Recurrence;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An income source to create. Its terms have always applied (ADR-0044).
 *
 * @param startDate the first day a paycheck can fall on, or null
 */
public record NewIncome(
        String name,
        PayTermsText terms,
        Recurrence recurrence,
        UUID accountId,
        LocalDate startDate) {}
