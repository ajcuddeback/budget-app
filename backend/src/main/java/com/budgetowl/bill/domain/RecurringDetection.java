package com.budgetowl.bill.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * "Looks like a bill" (#98, docs/features/bills-and-income.md): whether one payee's charges on one
 * account come at a steady interval with similar amounts.
 *
 * <p><b>Plain date and amount arithmetic</b>, no model and no clock: the caller passes today. So it
 * runs the same on every instance, with nothing sent anywhere (ADR-0016), and a test can say
 * exactly what it does.
 *
 * <p>The rule: walk back from the latest charge while each gap fits one cadence; at least {@link
 * #MINIMUM_OCCURRENCES} charges in that run, each within {@link #AMOUNT_BAND} of the latest, and
 * the latest recent enough that the next is not long overdue. Quarterly is not offered: a bill has
 * no quarterly schedule (ADR-0032's closed set).
 */
public final class RecurringDetection {

    /** "At least 3 occurrences" (#98). */
    public static final int MINIMUM_OCCURRENCES = 3;

    /** Each amount within 10% of the latest, as the check-in's recurring charges (step 3). */
    public static final BigDecimal AMOUNT_BAND = new BigDecimal("0.10");

    /** How often, as a bill's schedule can say it. */
    public enum Cadence {
        WEEKLY(6, 8, 4),
        FORTNIGHTLY(12, 16, 7),
        MONTHLY(27, 34, 10),
        YEARLY(358, 372, 31);

        private final int shortestGap;
        private final int longestGap;
        private final int grace;

        Cadence(int shortestGap, int longestGap, int grace) {
            this.shortestGap = shortestGap;
            this.longestGap = longestGap;
            this.grace = grace;
        }

        boolean fits(long gap) {
            return gap >= shortestGap && gap <= longestGap;
        }

        /** The next date after {@code date}. */
        public LocalDate after(LocalDate date) {
            return switch (this) {
                case WEEKLY -> date.plusWeeks(1);
                case FORTNIGHTLY -> date.plusWeeks(2);
                case MONTHLY -> date.plusMonths(1);
                case YEARLY -> date.plusYears(1);
            };
        }

        static Optional<Cadence> of(long gap) {
            for (Cadence cadence : values()) {
                if (cadence.fits(gap)) {
                    return Optional.of(cadence);
                }
            }
            return Optional.empty();
        }
    }

    /** One charge: its date and its size (never its sign). */
    public record Charge(LocalDate date, BigDecimal size) {

        public Charge {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(size, "size");
        }

        @Override
        public String toString() {
            return "Charge[date=" + date + "]";
        }
    }

    /**
     * A steady charge.
     *
     * @param amount the latest charge's size: what the bill would expect
     * @param tolerance the widest gap between an earlier charge and the latest, or null when every
     *     charge was the same: the bill's "amount varies ±"
     * @param nextDate the first date after the latest that is today or later
     */
    public record Pattern(
            Cadence cadence,
            int occurrences,
            LocalDate lastDate,
            BigDecimal amount,
            BigDecimal tolerance,
            LocalDate nextDate) {

        @Override
        public String toString() {
            return "Pattern[" + cadence + ", occurrences=" + occurrences + "]";
        }
    }

    private RecurringDetection() {}

    /**
     * @param charges one payee and account's charges, any order
     * @param today the household's today
     */
    public static Optional<Pattern> detect(List<Charge> charges, LocalDate today) {
        if (charges.size() < MINIMUM_OCCURRENCES) {
            return Optional.empty();
        }
        List<Charge> sorted = new ArrayList<>(charges);
        sorted.sort((left, right) -> left.date().compareTo(right.date()));
        Charge latest = sorted.getLast();
        if (latest.size().signum() <= 0 || latest.date().isAfter(today)) {
            return Optional.empty();
        }
        Charge before = sorted.get(sorted.size() - 2);
        Optional<Cadence> found = Cadence.of(ChronoUnit.DAYS.between(before.date(), latest.date()));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Cadence cadence = found.get();
        BigDecimal band = latest.size().multiply(AMOUNT_BAND);
        BigDecimal widest = BigDecimal.ZERO;
        int run = 1;
        Charge later = latest;
        for (int index = sorted.size() - 2; index >= 0; index--) {
            Charge earlier = sorted.get(index);
            long gap = ChronoUnit.DAYS.between(earlier.date(), later.date());
            BigDecimal off = earlier.size().subtract(latest.size()).abs();
            if (!cadence.fits(gap) || off.compareTo(band) > 0) {
                break;
            }
            widest = widest.max(off);
            run++;
            later = earlier;
        }
        if (run < MINIMUM_OCCURRENCES) {
            return Optional.empty();
        }
        LocalDate next = cadence.after(latest.date());
        // A charge that has stopped is not a bill: the next one is long overdue.
        if (next.plusDays(cadence.grace).isBefore(today)) {
            return Optional.empty();
        }
        while (next.isBefore(today)) {
            next = cadence.after(next);
        }
        BigDecimal tolerance =
                widest.signum() == 0 ? null : widest.setScale(2, RoundingMode.CEILING);
        return Optional.of(
                new Pattern(cadence, run, latest.date(), latest.size(), tolerance, next));
    }
}
