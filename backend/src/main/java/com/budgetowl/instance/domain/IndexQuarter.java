package com.budgetowl.instance.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * A calendar quarter, the period the house price index is published by (ADR-0072).
 *
 * @param year 1970 to 2200, as {@code V77} allows
 * @param quarter 1 to 4
 */
public record IndexQuarter(int year, int quarter) implements Comparable<IndexQuarter> {

    public static final int FIRST_YEAR = 1970;

    public static final int LAST_YEAR = 2200;

    public IndexQuarter {
        if (year < FIRST_YEAR || year > LAST_YEAR) {
            throw new IllegalArgumentException("a quarter's year is from 1970 to 2200");
        }
        if (quarter < 1 || quarter > 4) {
            throw new IllegalArgumentException("a quarter is 1 to 4");
        }
    }

    /** The quarter a day falls in. */
    public static IndexQuarter of(LocalDate day) {
        Objects.requireNonNull(day, "day");
        return new IndexQuarter(day.getYear(), (day.getMonthValue() - 1) / 3 + 1);
    }

    /** The last day of the quarter: the day an estimate from it is dated. */
    public LocalDate lastDay() {
        return YearMonth.of(year, quarter * 3).atEndOfMonth();
    }

    @Override
    public int compareTo(IndexQuarter other) {
        return year != other.year
                ? Integer.compare(year, other.year)
                : Integer.compare(quarter, other.quarter);
    }

    /** Whether {@code other} is the quarter just after this one. */
    public boolean isFollowedBy(IndexQuarter other) {
        return quartersTo(other) == 1;
    }

    /** How many quarters from this one to {@code other}: 1 for the next, negative for earlier. */
    public int quartersTo(IndexQuarter other) {
        return other.ordinal() - ordinal();
    }

    private int ordinal() {
        return year * 4 + quarter;
    }

    public boolean isAfter(IndexQuarter other) {
        return compareTo(other) > 0;
    }

    /** {@code 2026-Q3}, as the API writes a quarter. */
    @Override
    public String toString() {
        return year + "-Q" + quarter;
    }
}
