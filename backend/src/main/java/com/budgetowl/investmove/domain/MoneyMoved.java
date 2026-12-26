package com.budgetowl.investmove.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Objects;

/**
 * What an investment shows for a range (#161): what was put in, what was taken out, and how much it
 * has grown. Growth is worked out, never stored, and the screen says so:
 *
 * <pre>
 * growth = (value at the end − value at the start) − (put in − taken out)
 * </pre>
 *
 * <p>So a contribution is not growth, a withdrawal is not a loss, and a fall in the market reads as
 * negative growth. The value at the start is the value at the end of the range's first day, and
 * only money moved after that day counts, so money moved on the first day is inside the starting
 * value and counted once. With no value at the start or at the end there is no growth to show
 * (null), which is not zero.
 *
 * <p>Plain Java: {@code MoneyMovedTest} exercises it on its own.
 */
public final class MoneyMoved {

    private MoneyMoved() {}

    /** One move: its day and its ledger row's signed amount (negative left the account). */
    public record Move(LocalDate date, BigDecimal signed) {

        public Move {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(signed, "signed");
        }

        @Override
        public String toString() {
            return "Move[" + date + "]";
        }
    }

    /**
     * @param putIn the contributions' total, positive
     * @param takenOut the withdrawals' total, positive
     * @param growth null when either value is unknown
     */
    public record Summary(BigDecimal putIn, BigDecimal takenOut, BigDecimal growth) {

        @Override
        public String toString() {
            return "Summary[redacted]";
        }
    }

    /**
     * @param start the range's first day: moves on it are inside {@code valueAtStart}
     * @param end the range's last day, included
     * @param valueAtStart the value at the end of {@code start}, or null for none
     * @param valueAtEnd the value at the end of {@code end}, or null for none
     * @param moves every move of the investment; those outside {@code (start, end]} are ignored
     */
    public static Summary over(
            LocalDate start,
            LocalDate end,
            BigDecimal valueAtStart,
            BigDecimal valueAtEnd,
            Collection<Move> moves) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        BigDecimal putIn = BigDecimal.ZERO;
        BigDecimal takenOut = BigDecimal.ZERO;
        for (Move move : moves) {
            if (!move.date().isAfter(start) || move.date().isAfter(end)) {
                continue;
            }
            if (move.signed().signum() < 0) {
                putIn = putIn.add(move.signed().negate());
            } else {
                takenOut = takenOut.add(move.signed());
            }
        }
        BigDecimal growth =
                valueAtStart == null || valueAtEnd == null
                        ? null
                        : valueAtEnd.subtract(valueAtStart).subtract(putIn.subtract(takenOut));
        return new Summary(putIn, takenOut, growth);
    }
}
