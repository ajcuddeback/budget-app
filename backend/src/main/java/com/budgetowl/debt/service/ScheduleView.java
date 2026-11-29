package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

/**
 * A debt's amortization schedule, month by month, grouped by year (#50; docs/features/debt-plan.md,
 * The schedule). An estimate on the monthly-interest rule.
 *
 * @param source {@code PLAN}, the rung's rows from the selected ladder, so the total interest is
 *     the rung's and the last row is its payoff month at zero; or {@code OWN}, the debt's own
 *     projection, for a debt the ladder does not rank
 * @param reason null, or why there is no schedule ({@code never-clears}, {@code paid-off})
 */
public record ScheduleView(
        String source,
        Currency currency,
        YearMonth payoffMonth,
        Money totalInterest,
        Money totalPaid,
        String reason,
        List<Year> years) {

    public ScheduleView {
        years = List.copyOf(years);
    }

    /** One calendar year of rows, with its totals. */
    public record Year(
            int year,
            Money paid,
            Money interest,
            Money principal,
            Money closingBalance,
            List<ProjectionMonth> months) {

        public Year {
            months = List.copyOf(months);
        }

        @Override
        public String toString() {
            return "Year[year=" + year + ", months=" + months.size() + "]";
        }
    }

    /** The rows, grouped by calendar year, with each year's totals. */
    public static ScheduleView of(
            String source, Currency currency, List<ProjectionMonth> rows, String reason) {
        Money interest = Money.zero(currency);
        Money paid = Money.zero(currency);
        List<Year> years = new ArrayList<>();
        List<ProjectionMonth> current = new ArrayList<>();
        for (ProjectionMonth row : rows) {
            interest = interest.plus(row.interest());
            paid = paid.plus(row.amount());
            if (!current.isEmpty() && current.get(0).month().getYear() != row.month().getYear()) {
                years.add(yearOf(current, currency));
                current = new ArrayList<>();
            }
            current.add(row);
        }
        if (!current.isEmpty()) {
            years.add(yearOf(current, currency));
        }
        ProjectionMonth last = rows.isEmpty() ? null : rows.get(rows.size() - 1);
        boolean clears = last != null && last.clearsTheDebt();
        return new ScheduleView(
                source,
                currency,
                clears ? last.month() : null,
                rows.isEmpty() ? null : interest,
                rows.isEmpty() ? null : paid,
                reason,
                years);
    }

    private static Year yearOf(List<ProjectionMonth> months, Currency currency) {
        Money paid = Money.zero(currency);
        Money interest = Money.zero(currency);
        Money principal = Money.zero(currency);
        for (ProjectionMonth row : months) {
            paid = paid.plus(row.amount());
            interest = interest.plus(row.interest());
            principal = principal.plus(row.principal());
        }
        ProjectionMonth last = months.get(months.size() - 1);
        return new Year(
                last.month().getYear(), paid, interest, principal, last.balanceAfter(), months);
    }

    @Override
    public String toString() {
        return "ScheduleView[source=" + source + ", years=" + years.size() + "]";
    }
}
