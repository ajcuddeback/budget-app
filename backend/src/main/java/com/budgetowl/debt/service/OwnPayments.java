package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * What a debt pays on its own in a month: its floor in the ladder and the payment its own
 * projection makes (docs/features/debt-plan.md, What a debt pays each month; ADR-0047).
 *
 * <p>Without a bill cadence it is the minimum, every month. With one, it is what goes toward the
 * loan per payment times the bill's dates in the month. Either way the debt's own {@code
 * extraPerMonth} is on top.
 *
 * @param minimum the monthly minimum, always entered
 * @param cadence the linked bill's recurrence, or null when the bill has no cadence the projection
 *     can use: none linked, retired, irregular, one-time, or in another currency. A yearly or
 *     every-few-months bill has one (#210): the debt is paid on the bill's dates and nothing in the
 *     months between ({@link #skips})
 * @param split what one bill payment is made of, or null without a cadence
 * @param extraPerMonth the household's own regular extra, zero for none
 * @param billAmountOn what one payment of the bill is on a date, when the bill's amount is dated
 *     (ADR-0056) and changes in the months this covers; null for the one {@code split.billAmount}
 *     on every date. A month whose dates straddle a change pays each date at its own amount
 * @param laterBillChange the first date after the split's day on which the bill's amount changes,
 *     within the months a projection covers; null when it does not. A change beyond them cannot
 *     move a projection, so it is not recorded here (ADR-0056)
 * @param billStartDate the linked bill's first day (#210), or null: no date before it pays the
 *     debt, and no month before its month is skipped
 * @param billEndDate the linked bill's last day (#85), or null when it goes on. The bill pays the
 *     debt on its dates up to and including it; a month in which it has no such date, the month it
 *     ends in included, pays the minimum, exactly as if no bill were linked. That is the month's
 *     bills term too: a bill that falls in a month carries the debt's minimum there, and one that
 *     does not leaves it to be counted on its own (bills-and-income.md, "What is left to spend")
 */
public record OwnPayments(
        Money minimum,
        Recurrence cadence,
        BillSplit split,
        Money extraPerMonth,
        Function<LocalDate, Money> billAmountOn,
        LocalDate laterBillChange,
        LocalDate billEndDate,
        LocalDate billStartDate) {

    /** A bill with no start date: every debt before a bill's start was read here (#210). */
    public OwnPayments(
            Money minimum,
            Recurrence cadence,
            BillSplit split,
            Money extraPerMonth,
            Function<LocalDate, Money> billAmountOn,
            LocalDate laterBillChange,
            LocalDate billEndDate) {
        this(
                minimum,
                cadence,
                split,
                extraPerMonth,
                billAmountOn,
                laterBillChange,
                billEndDate,
                null);
    }

    /** A bill that goes on: every debt before a bill could end. */
    public OwnPayments(
            Money minimum,
            Recurrence cadence,
            BillSplit split,
            Money extraPerMonth,
            Function<LocalDate, Money> billAmountOn,
            LocalDate laterBillChange) {
        this(minimum, cadence, split, extraPerMonth, billAmountOn, laterBillChange, null);
    }

    /** A bill amount that is dated, with no change of it known to fall in the projection window. */
    public OwnPayments(
            Money minimum,
            Recurrence cadence,
            BillSplit split,
            Money extraPerMonth,
            Function<LocalDate, Money> billAmountOn) {
        this(minimum, cadence, split, extraPerMonth, billAmountOn, null, null);
    }

    /** Paid at one bill amount on every date: every debt before the bill's amount was dated. */
    public OwnPayments(Money minimum, Recurrence cadence, BillSplit split, Money extraPerMonth) {
        this(minimum, cadence, split, extraPerMonth, null, null, null);
    }

    public OwnPayments {
        Objects.requireNonNull(minimum, "minimum");
        Objects.requireNonNull(extraPerMonth, "extraPerMonth");
        if ((cadence == null) != (split == null)) {
            throw new IllegalArgumentException("a cadence and a split come together");
        }
    }

    /** The minimum every month and nothing else: every debt before ADR-0047. */
    public static OwnPayments minimumOnly(Money minimum) {
        return new OwnPayments(minimum, null, null, Money.zero(minimum.currency()));
    }

    /**
     * The debt's own payment in {@code month}.
     *
     * <p>A month with three fortnightly dates pays three times; a month's interest is still charged
     * once, on its opening balance (ADR-0043).
     */
    public Money paymentIn(YearMonth month) {
        Money base = minimum;
        List<LocalDate> dates = cadence == null ? List.of() : billDatesIn(month);
        if (skips(month)) {
            // A month a yearly or every-few-months bill skips: the bill pays the debt on its own
            // dates, and the minimum it stands for is not paid as well (#210).
            base = Money.zero(minimum.currency());
        } else if (!dates.isEmpty()) {
            if (billAmountOn == null) {
                base = split.towardTheLoan().times(dates.size());
            } else {
                base = Money.zero(minimum.currency());
                for (LocalDate date : dates) {
                    base =
                            base.plus(
                                    split.withBillAmount(billAmountOn.apply(date)).towardTheLoan());
                }
            }
        }
        return base.plus(extraPerMonth);
    }

    /**
     * The bill's dates in {@code month} that pay the debt: none after its end date (#85). Empty for
     * a month the bill no longer falls in, which then pays the minimum. Before the end, every date
     * the cadence gives, as it always was.
     */
    private List<LocalDate> billDatesIn(YearMonth month) {
        List<LocalDate> dates = cadence.datesIn(month);
        if (billStartDate != null && !month.isAfter(YearMonth.from(billStartDate))) {
            // None before the bill starts (#210), as the bill itself projects none.
            dates = dates.stream().filter(date -> !date.isBefore(billStartDate)).toList();
        }
        if (billEndDate == null || month.isBefore(YearMonth.from(billEndDate))) {
            return dates;
        }
        return dates.stream().filter(date -> !date.isAfter(billEndDate)).toList();
    }

    /**
     * Whether {@code month} is one the linked bill skips: a {@code YEARLY} or {@code
     * EVERY_N_MONTHS} bill with no date in it, between its first date and the month it ends. Such a
     * bill pays the debt on its own dates, so in its other months the debt pays nothing on its own
     * and its minimum is not counted in what is left (#210). Never for a bill that falls every
     * month, for one before its start or first due date, or from the month the bill ends: those
     * months pay the minimum, as a debt with no bill does. A bill that does not cover the months it
     * stands for is given no cadence ({@link BillSplit#coversItsMonths}), so it never skips.
     */
    public boolean skips(YearMonth month) {
        if (cadence == null || !isSparse(cadence.kind())) {
            return false;
        }
        if (billEndDate != null && !month.isBefore(YearMonth.from(billEndDate))) {
            return false;
        }
        if (billStartDate != null && month.isBefore(YearMonth.from(billStartDate))) {
            return false;
        }
        if (cadence.kind() == ScheduleKind.EVERY_N_MONTHS
                && month.isBefore(YearMonth.from(cadence.anchorDate()))) {
            return false;
        }
        return cadence.datesIn(month).isEmpty();
    }

    /** A schedule that falls in some months and not others: once a year, or every few months. */
    public static boolean isSparse(ScheduleKind kind) {
        return kind == ScheduleKind.YEARLY || kind == ScheduleKind.EVERY_N_MONTHS;
    }

    /**
     * The most {@link #paymentIn} can be in any month: a monthly bill falls once, a fortnightly one
     * at most three times and a weekly one at most five. An upper bound, for deciding before
     * iterating that a plan can pay nothing.
     */
    public Money mostInAMonth() {
        Money base = minimum;
        if (cadence != null) {
            int most =
                    switch (split.kind()) {
                        case MONTHLY, YEARLY, EVERY_N_MONTHS -> 1;
                        case FORTNIGHTLY -> 3;
                        case WEEKLY -> 5;
                        // No cadence is built for these; bound them as generously as weekly.
                        case IRREGULAR, ONE_TIME -> 5;
                    };
            base = split.towardTheLoan().times(most);
            boolean paysMinimumSometimes = billEndDate != null || isSparse(split.kind());
            if (paysMinimumSometimes && minimum.compareTo(base) > 0) {
                // After the bill ends, or before an every-few-months bill's first date, the debt
                // pays its minimum, which may be the larger (#85, #210).
                base = minimum;
            }
        }
        return base.plus(extraPerMonth);
    }

    /**
     * The minimum every month with nothing on top: the ordinary recurrence. A monthly bill that
     * puts exactly the minimum toward the loan is that too, since it falls once in every month.
     */
    public boolean isMinimumOnly() {
        if (!extraPerMonth.isZero()) {
            return false;
        }
        return cadence == null
                || (split.kind() == ScheduleKind.MONTHLY && split.towardTheLoan().equals(minimum));
    }

    /** Amounts are never logged. */
    @Override
    public String toString() {
        return "OwnPayments[cadence=" + (cadence == null ? "none" : cadence.kind()) + "]";
    }

    /**
     * What one payment of the linked bill is made of.
     *
     * @param kind the bill's schedule
     * @param paymentsPerYear 12, 26 or 52; 1 for a yearly bill, and {@code 12 ÷ N} rounded down for
     *     one every N months (a label only)
     * @param billAmount one payment of the bill
     * @param minimumPerPayment {@code round(minimum × 12 ÷ paymentsPerYear)}; the minimum itself
     *     for a monthly bill
     * @param escrow per payment, zero for none; likewise {@code insurance} and {@code fees}
     * @param confirmed the household has said what the bill carries
     */
    public record BillSplit(
            ScheduleKind kind,
            int paymentsPerYear,
            Money billAmount,
            Money minimumPerPayment,
            Money escrow,
            Money insurance,
            Money fees,
            boolean confirmed) {

        public BillSplit {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(billAmount, "billAmount");
            Objects.requireNonNull(minimumPerPayment, "minimumPerPayment");
            Objects.requireNonNull(escrow, "escrow");
            Objects.requireNonNull(insurance, "insurance");
            Objects.requireNonNull(fees, "fees");
        }

        /**
         * Payments a year for a schedule the projection can follow, or 0 for one it cannot. For
         * {@code EVERY_N_MONTHS} use {@link #paymentsPerYear(Recurrence)}, which knows N.
         */
        public static int paymentsPerYear(ScheduleKind kind) {
            return switch (kind) {
                case MONTHLY -> 12;
                case FORTNIGHTLY -> 26;
                case WEEKLY -> 52;
                case YEARLY -> 1;
                // Needs the count: see paymentsPerYear(Recurrence).
                case EVERY_N_MONTHS, IRREGULAR, ONE_TIME -> 0;
            };
        }

        /**
         * Payments a year of {@code cadence}: as {@link #paymentsPerYear(ScheduleKind)}, and for
         * every N months the whole payments in a year, {@code 12 ÷ N} rounded down (at least 1).
         * Only a label: the minimum per payment is worked from the months instead ({@link
         * #minimumPerPayment(Money, Recurrence)}), so an N that does not divide 12 loses nothing.
         */
        public static int paymentsPerYear(Recurrence cadence) {
            return cadence.kind() == ScheduleKind.EVERY_N_MONTHS
                    ? Math.max(1, 12 / cadence.everyMonths())
                    : paymentsPerYear(cadence.kind());
        }

        /**
         * Whether one payment covers the months it stands for: what it puts toward the loan is at
         * least the minimum per payment (the minimum × 12 for a yearly bill, × N for one every N
         * months). Only such a yearly or every-few-months bill is followed (#210); one that falls
         * short leaves the debt paying its minimum every month, as before such a bill had a
         * cadence, so `left` is never raised by more than the bill pays.
         */
        public boolean coversItsMonths() {
            return towardTheLoan().compareTo(minimumPerPayment) >= 0;
        }

        /**
         * Whether the projection can follow a bill on {@code kind}: it falls on dates of its own.
         */
        public static boolean hasCadence(ScheduleKind kind) {
            return kind != ScheduleKind.IRREGULAR && kind != ScheduleKind.ONE_TIME;
        }

        /**
         * The debt's monthly minimum as one payment of {@code cadence}: itself for a monthly bill,
         * twelve months' for a yearly one, N months' for one every N months (#210), and {@code
         * round(minimum × 12 ÷ 26 or 52)} for a fortnightly or weekly one.
         */
        public static Money minimumPerPayment(Money minimum, Recurrence cadence) {
            return switch (cadence.kind()) {
                case YEARLY -> minimum.times(12);
                case EVERY_N_MONTHS -> minimum.times(cadence.everyMonths());
                default -> minimumPerPayment(minimum, paymentsPerYear(cadence.kind()));
            };
        }

        /** {@code round(minimum × 12 ÷ paymentsPerYear, minor unit, HALF_EVEN)}. */
        public static Money minimumPerPayment(Money minimum, int paymentsPerYear) {
            if (paymentsPerYear == 12) {
                return minimum;
            }
            Currency currency = minimum.currency();
            int digits = currency.getDefaultFractionDigits();
            int scale = digits < 0 ? Money.SCALE : Math.min(digits, Money.SCALE);
            BigDecimal each =
                    minimum.amount()
                            .multiply(BigDecimal.valueOf(12))
                            .divide(
                                    BigDecimal.valueOf(paymentsPerYear),
                                    scale,
                                    RoundingMode.HALF_EVEN);
            return Money.of(each, currency);
        }

        /** The same split with one payment of the bill at another amount. */
        public BillSplit withBillAmount(Money amount) {
            return new BillSplit(
                    kind,
                    paymentsPerYear,
                    amount,
                    minimumPerPayment,
                    escrow,
                    insurance,
                    fees,
                    confirmed);
        }

        public Money parts() {
            return escrow.plus(insurance).plus(fees);
        }

        /** The bill is above the minimum per payment and nobody has said what the rest is. */
        public boolean needsConfirming() {
            return !confirmed && billAmount.compareTo(minimumPerPayment) > 0;
        }

        /** The parts add up to more than the bill: stored, and the loan is paid nothing from it. */
        public boolean partsExceedBill() {
            return parts().compareTo(billAmount) > 0;
        }

        /**
         * What one payment puts toward the loan: the bill less its parts, never negative, or the
         * minimum per payment while the split is unconfirmed.
         */
        public Money towardTheLoan() {
            if (needsConfirming()) {
                return minimumPerPayment;
            }
            return atLeastZero(billAmount.minus(parts()));
        }

        /** {@code max(0, toward − minimum per payment)}: what the page calls the extra. */
        public Money extraPerPayment() {
            return atLeastZero(towardTheLoan().minus(minimumPerPayment));
        }

        /** What the unconfirmed bill carries above the minimum per payment, or zero. */
        public Money unexplained() {
            return needsConfirming()
                    ? billAmount.minus(minimumPerPayment)
                    : Money.zero(billAmount.currency());
        }

        /**
         * What a recorded payment of the bill puts toward the loan, by the same rule: {@code paid}
         * less the parts, or, while the split needs confirming, no more than the minimum per
         * payment.
         */
        public Money towardTheLoanOf(Money paid) {
            if (needsConfirming() && paid.compareTo(minimumPerPayment) > 0) {
                return minimumPerPayment;
            }
            return atLeastZero(paid.minus(parts()));
        }

        private static Money atLeastZero(Money money) {
            return money.isNegative() ? Money.zero(money.currency()) : money;
        }

        /** Amounts are never logged. */
        @Override
        public String toString() {
            return "BillSplit[kind=" + kind + ", confirmed=" + confirmed + "]";
        }
    }
}
