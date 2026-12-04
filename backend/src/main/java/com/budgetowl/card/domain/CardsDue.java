package com.budgetowl.card.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;

/**
 * When a card's payment is due, and since when "did you pay it?" looks for one (docs/features/
 * money-flow.md, "Pay a card", the weekly check-in's Bills step).
 *
 * <p>Pure date arithmetic, so the month-end cases are tested without a database. A day past a
 * month's end means its last day, as everywhere a card's day is read: a due day of 31 is the 28th
 * (the 29th) in February and the 30th in April.
 */
public final class CardsDue {

    /** A due date counts when it fell in the last this-many days or falls in the next. */
    public static final int WINDOW_DAYS = 7;

    private CardsDue() {}

    /**
     * The due date within {@link #WINDOW_DAYS} days of {@code today}, either way, or empty when the
     * card's due day does not fall there. At most one can: due dates are a month apart.
     */
    public static Optional<LocalDate> dueDateNear(LocalDate today, int dueDay) {
        YearMonth here = YearMonth.from(today);
        for (YearMonth month : new YearMonth[] {here.minusMonths(1), here, here.plusMonths(1)}) {
            LocalDate due = dayIn(month, dueDay);
            if (!due.isBefore(today.minusDays(WINDOW_DAYS))
                    && !due.isAfter(today.plusDays(WINDOW_DAYS))) {
                return Optional.of(due);
            }
        }
        return Optional.empty();
    }

    /**
     * The first day a payment counts as the answer to "did you pay it?": a payment dated on or
     * after it means the card was paid.
     *
     * <p>With a statement day it is the card's last statement day before the due date, but never
     * one that has not come yet (a due date a few days off can follow a statement not yet closed:
     * the statement that matters is the one before). Without one it is the first of the month
     * before the due date.
     */
    public static LocalDate paidSince(LocalDate dueDate, LocalDate today, Integer statementDay) {
        if (statementDay == null) {
            return dueDate.minusMonths(1).withDayOfMonth(1);
        }
        LocalDate before = dueDate.minusDays(1);
        LocalDate anchor = before.isAfter(today) ? today : before;
        LocalDate candidate = dayIn(YearMonth.from(anchor), statementDay);
        return candidate.isAfter(anchor)
                ? dayIn(YearMonth.from(anchor).minusMonths(1), statementDay)
                : candidate;
    }

    /** Day {@code day} of {@code month}, or its last day when the month is shorter. */
    public static LocalDate dayIn(YearMonth month, int day) {
        return month.atDay(Math.min(day, month.lengthOfMonth()));
    }

    /** The next date on or after {@code today} that the due day falls on. */
    public static LocalDate nextDueDate(LocalDate today, int dueDay) {
        LocalDate thisMonth = dayIn(YearMonth.from(today), dueDay);
        return thisMonth.isBefore(today)
                ? dayIn(YearMonth.from(today).plusMonths(1), dueDay)
                : thisMonth;
    }
}
