package com.budgetowl.income.service;

import com.budgetowl.income.domain.PayKind;

/**
 * Pay terms as they arrive: decimal strings, parsed by {@code IncomeService} (ADR-0006).
 *
 * @param amount per paycheck, for {@code FIXED}
 * @param hourlyRate take-home per hour, and {@code minHours}–{@code maxHours} per week, for {@code
 *     HOURLY}
 */
public record PayTermsText(
        PayKind kind, String amount, String hourlyRate, String minHours, String maxHours) {

    /** A fixed amount per paycheck — what an older client means by {@code amount} alone. */
    public static PayTermsText fixed(String amount) {
        return new PayTermsText(PayKind.FIXED, amount, null, null, null);
    }

    /** Redacted: it carries somebody's pay. */
    @Override
    public String toString() {
        return "PayTermsText[kind=" + kind + "]";
    }
}
