package com.budgetowl.income.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.income.domain.IncomeTerms;
import com.budgetowl.income.domain.PayKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

/** One row of a source's pay terms, as a value (see {@link IncomeSourceRow}). */
public record IncomeTermRow(
        UUID incomeSourceId,
        LocalDate effectiveFrom,
        PayKind payKind,
        BigDecimal amount,
        BigDecimal hourlyRate,
        BigDecimal minHours,
        BigDecimal maxHours) {

    public static IncomeTermRow of(IncomeTerms terms, Recurrence recurrence, Currency currency) {
        return new IncomeTermRow(
                terms.incomeSourceId(),
                terms.effectiveFrom().orElse(null),
                terms.payKind(),
                terms.payKind() == PayKind.FIXED
                        ? terms.paycheck(recurrence, currency).amount()
                        : null,
                terms.hourlyRate().orElse(null),
                terms.minHours().orElse(null),
                terms.maxHours().orElse(null));
    }

    public static IncomeTermRow fixed(UUID sourceId, LocalDate effectiveFrom, BigDecimal amount) {
        return new IncomeTermRow(sourceId, effectiveFrom, PayKind.FIXED, amount, null, null, null);
    }

    /** The plan figure for one paycheck, as {@link IncomeTerms#paycheck} works it out. */
    public Money paycheck(Recurrence schedule, Currency currency) {
        if (payKind == PayKind.FIXED) {
            return Money.of(amount, currency);
        }
        return IncomeTerms.hourlyPaycheck(hourlyRate, minHours, schedule, currency);
    }

    /** The high-end paycheck of hourly terms; empty for a fixed amount. */
    public Optional<Money> maxPaycheck(Recurrence schedule, Currency currency) {
        if (payKind == PayKind.FIXED) {
            return Optional.empty();
        }
        return Optional.of(IncomeTerms.hourlyPaycheck(hourlyRate, maxHours, schedule, currency));
    }

    /** The terms in force on {@code date}: the latest started on or before it, else undated. */
    public static IncomeTermRow inEffectOn(Collection<IncomeTermRow> all, LocalDate date) {
        IncomeTermRow best = null;
        for (IncomeTermRow row : all) {
            if (row.effectiveFrom != null && row.effectiveFrom.isAfter(date)) {
                continue;
            }
            if (best == null || startsAfter(row, best)) {
                best = row;
            }
        }
        if (best == null) {
            throw new IllegalStateException("an income source has no terms for a date");
        }
        return best;
    }

    /** The terms that start last: what the source pays from now on. */
    public static IncomeTermRow latest(Collection<IncomeTermRow> all) {
        IncomeTermRow best = null;
        for (IncomeTermRow row : all) {
            if (best == null || startsAfter(row, best)) {
                best = row;
            }
        }
        if (best == null) {
            throw new IllegalStateException("an income source has no terms");
        }
        return best;
    }

    private static boolean startsAfter(IncomeTermRow candidate, IncomeTermRow current) {
        if (candidate.effectiveFrom == null) {
            return false;
        }
        return current.effectiveFrom == null
                || candidate.effectiveFrom.isAfter(current.effectiveFrom);
    }
}
