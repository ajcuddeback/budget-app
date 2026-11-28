package com.budgetowl.common;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

/**
 * The years a date or month in a request may fall in: 1900 to 9999.
 *
 * <p>Not a product rule. A date outside it is a request with no meaning in it, and an unbounded one
 * parses — {@code 0001-01-01}, {@code -5000-01-01}, {@code +5874898-01-01} — and reaches
 * PostgreSQL's date range, or a schedule walk, with it.
 */
public final class CalendarRange {

    public static final int EARLIEST_YEAR = 1900;

    public static final int LATEST_YEAR = 9999;

    private CalendarRange() {}

    /**
     * {@code date} unchanged, null included.
     *
     * @throws InvalidRequestException {@code 400 validation-failed} naming {@code field}
     */
    public static LocalDate within(LocalDate date, String field) {
        if (date != null && outside(date.getYear())) {
            throw refused(field);
        }
        return date;
    }

    /**
     * {@code month} unchanged, null included.
     *
     * @throws InvalidRequestException {@code 400 validation-failed} naming {@code field}
     */
    public static YearMonth within(YearMonth month, String field) {
        if (month != null && outside(month.getYear())) {
            throw refused(field);
        }
        return month;
    }

    private static boolean outside(int year) {
        return year < EARLIEST_YEAR || year > LATEST_YEAR;
    }

    private static InvalidRequestException refused(String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "a date must be between " + EARLIEST_YEAR + " and " + LATEST_YEAR,
                Map.of("field", field));
    }
}
