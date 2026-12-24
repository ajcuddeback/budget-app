package com.budgetowl.asset.domain;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A vehicle's depreciation curve (#151, ADR-0073): what it is estimated to be worth each month
 * after the point the curve starts from. Pure arithmetic: no clock, no database, no network.
 *
 * <p><b>The curve.</b> A declining balance by the year: after {@code n} whole years the vehicle is
 * worth {@code start × (1 − rate)ⁿ}. A car <b>bought new</b>, with the curve starting at its
 * purchase, loses {@link #NEW_FIRST_YEAR_DROP} (or the yearly rate, if that is more) in its first
 * year instead. Between two year ends the value falls in twelve equal monthly steps, so every
 * figure is exact {@link BigDecimal} arithmetic with no root and no {@code double}. It never falls
 * below {@link #FLOOR} of the starting value, or one minor unit. Each point is rounded half-even to
 * the currency's minor unit once, at the end.
 *
 * <p><b>The points.</b> One on each monthly anniversary of the start ({@link LocalDate#plusMonths},
 * so the 31st becomes the month's last day), and on the start itself when the start is the
 * purchase. A point is kept only when the rounded value changes, so the curve stops once it reaches
 * the floor.
 *
 * @param start the starting value, above zero, in the asset's currency
 * @param startDate the day the curve starts from
 * @param ratePercent the yearly drop, a percentage from {@link #MINIMUM_RATE} to {@link
 *     #MAXIMUM_RATE} with at most one decimal
 * @param firstYearDrop whether the first year is a new car's bigger drop
 * @param includeStart whether the start is itself a point (the purchase), or is already an entry (a
 *     value the household typed)
 */
public record VehicleDepreciation(
        Money start,
        LocalDate startDate,
        BigDecimal ratePercent,
        boolean firstYearDrop,
        boolean includeStart) {

    /** About 15 % a year; ADR-0073 gives the sources. */
    public static final BigDecimal DEFAULT_RATE = new BigDecimal("15.0");

    public static final BigDecimal MINIMUM_RATE = new BigDecimal("5");

    public static final BigDecimal MAXIMUM_RATE = new BigDecimal("40");

    /** A new car's first year, as a fraction. */
    public static final BigDecimal NEW_FIRST_YEAR_DROP = new BigDecimal("0.20");

    /** The curve never goes below this fraction of where it started. */
    public static final BigDecimal FLOOR = new BigDecimal("0.10");

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private static final BigDecimal TWELVE = new BigDecimal("12");

    /** Ample for 45 years of powers; every figure is rounded once, at the end. */
    private static final MathContext PRECISION = MathContext.DECIMAL128;

    /** One point of the curve. */
    public record Point(LocalDate date, Money value) {}

    public VehicleDepreciation {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(startDate, "startDate");
        if (start.amount().signum() <= 0) {
            throw new IllegalArgumentException("a curve starts above zero");
        }
        if (!isRateAllowed(ratePercent)) {
            throw new IllegalArgumentException(
                    "a yearly rate is from " + MINIMUM_RATE + " to " + MAXIMUM_RATE + " percent");
        }
    }

    /** From 5 to 40 percent, with at most one decimal. */
    public static boolean isRateAllowed(BigDecimal ratePercent) {
        return ratePercent != null
                && ratePercent.compareTo(MINIMUM_RATE) >= 0
                && ratePercent.compareTo(MAXIMUM_RATE) <= 0
                && ratePercent.stripTrailingZeros().scale() <= 1;
    }

    /**
     * Whether a car was bought new: as the household said, or, when it did not say, when its model
     * year is the purchase year or later.
     */
    public static boolean boughtNew(Boolean said, Integer modelYear, LocalDate purchased) {
        if (said != null) {
            return said;
        }
        return modelYear != null && purchased != null && modelYear >= purchased.getYear();
    }

    /**
     * The lowest it is ever estimated at: {@link #FLOOR} of the start, rounded once, and never less
     * than one minor unit, so a tiny start never rounds to an estimate of nothing.
     */
    public Money floor() {
        BigDecimal floor = start.amount().multiply(FLOOR);
        BigDecimal oneUnit = BigDecimal.ONE.movePointLeft(minorDigits());
        return rounded(floor.max(oneUnit));
    }

    /** The estimate a whole number of months after the start. */
    public Money valueAfterMonths(int months) {
        if (months < 0) {
            throw new IllegalArgumentException("months cannot be negative");
        }
        BigDecimal from = yearFactor(months / 12);
        BigDecimal to = yearFactor(months / 12 + 1);
        BigDecimal step =
                to.subtract(from, PRECISION)
                        .multiply(BigDecimal.valueOf(months % 12), PRECISION)
                        .divide(TWELVE, PRECISION);
        BigDecimal exact = start.amount().multiply(from.add(step, PRECISION), PRECISION);
        Money value = rounded(exact);
        Money floor = floor();
        return value.compareTo(floor) < 0 ? floor : value;
    }

    /** Every point dated on or before {@code through}, oldest first; empty before the start. */
    public List<Point> pointsThrough(LocalDate through) {
        List<Point> points = new ArrayList<>();
        Money floor = floor();
        Money previous = includeStart ? null : valueAfterMonths(0);
        for (int months = includeStart ? 0 : 1; ; months++) {
            LocalDate date = startDate.plusMonths(months);
            if (date.isAfter(through)) {
                break;
            }
            Money value = valueAfterMonths(months);
            if (previous == null || value.compareTo(previous) != 0) {
                points.add(new Point(date, value));
            }
            if (value.compareTo(floor) == 0) {
                break;
            }
            previous = value;
        }
        return List.copyOf(points);
    }

    /**
     * The day of the first point after {@code day}, or empty once the curve has reached its floor
     * by then. A point falls at most a month after any day.
     */
    public Optional<LocalDate> nextPointAfter(LocalDate day) {
        return pointsThrough(day.plusMonths(1)).stream()
                .map(Point::date)
                .filter(date -> date.isAfter(day))
                .findFirst();
    }

    /** What is left after {@code years} whole years, as a fraction of the start. */
    private BigDecimal yearFactor(int years) {
        if (years == 0) {
            return BigDecimal.ONE;
        }
        BigDecimal rate = ratePercent.divide(HUNDRED, PRECISION);
        BigDecimal keep = BigDecimal.ONE.subtract(rate);
        if (!firstYearDrop) {
            return keep.pow(years, PRECISION);
        }
        BigDecimal firstKeep = BigDecimal.ONE.subtract(NEW_FIRST_YEAR_DROP.max(rate));
        return firstKeep.multiply(keep.pow(years - 1, PRECISION), PRECISION);
    }

    private Money rounded(BigDecimal amount) {
        return Money.of(amount.setScale(minorDigits(), RoundingMode.HALF_EVEN), start.currency());
    }

    private int minorDigits() {
        return Math.max(start.currency().getDefaultFractionDigits(), 0);
    }

    /** No amount: an estimate says what a car is worth. */
    @Override
    public String toString() {
        return "VehicleDepreciation[startDate=" + startDate + "]";
    }
}
