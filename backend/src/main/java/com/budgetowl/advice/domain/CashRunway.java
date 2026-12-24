package com.budgetowl.advice.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * What one account would hold, day by day, between today and a card's due date: its balance now,
 * the bills expected to leave it and the pay expected to arrive in it (docs/features/money-flow.md,
 * "Tips"). A card payment is either taken today (a tip: pay now and still meet the bills) or on the
 * due date (Over by's flag: can the pay that arrives first cover it).
 *
 * <p>On one day a bill leaves before pay arrives, so a same-day paycheck never covers a same-day
 * bill. That is the cautious reading: a tip that says money is there when it is not is the harm
 * this guards against.
 *
 * <p>Plain arithmetic: no database and no clock, so {@code CashRunwayTest} covers it alone.
 */
public final class CashRunway {

    private CashRunway() {}

    /** A bill leaving the account, or pay arriving in it. */
    public enum Kind {
        BILL,
        INCOME
    }

    /**
     * @param amount positive, whichever way it goes
     */
    public record Movement(LocalDate date, Kind kind, BigDecimal amount) {

        public Movement {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(amount, "amount");
        }

        @Override
        public String toString() {
            return "Movement[date=" + date + ", kind=" + kind + "]";
        }
    }

    /**
     * @param balance what the account holds now
     * @param payment the card payment taken
     * @param bills what the bills in the window come to
     * @param income what the pay in the window comes to
     * @param lowest the lowest the account goes, the payment included
     * @param end what it holds after the last movement and the payment
     */
    public record Result(
            BigDecimal balance,
            BigDecimal payment,
            BigDecimal bills,
            BigDecimal income,
            BigDecimal lowest,
            BigDecimal end) {

        /** It never goes below zero. */
        public boolean covers() {
            return lowest.signum() >= 0;
        }

        @Override
        public String toString() {
            return "Result[covers=" + covers() + "]";
        }
    }

    private static final Comparator<Movement> IN_ORDER =
            Comparator.comparing(Movement::date).thenComparing(Movement::kind);

    /** The payment leaves today, before anything else. */
    public static Result payingToday(
            BigDecimal balance, BigDecimal payment, Collection<Movement> movements) {
        return run(balance, payment, movements, true);
    }

    /** The payment leaves on the due date, after everything else in the window. */
    public static Result payingOnTheDueDate(
            BigDecimal balance, BigDecimal payment, Collection<Movement> movements) {
        return run(balance, payment, movements, false);
    }

    private static Result run(
            BigDecimal balance,
            BigDecimal payment,
            Collection<Movement> movements,
            boolean payFirst) {
        List<Movement> ordered = new ArrayList<>(movements);
        ordered.sort(IN_ORDER);
        BigDecimal running = balance;
        BigDecimal lowest = balance;
        if (payFirst) {
            running = running.subtract(payment);
            lowest = lowest.min(running);
        }
        BigDecimal bills = BigDecimal.ZERO;
        BigDecimal income = BigDecimal.ZERO;
        for (Movement movement : ordered) {
            if (movement.kind() == Kind.BILL) {
                running = running.subtract(movement.amount());
                bills = bills.add(movement.amount());
            } else {
                running = running.add(movement.amount());
                income = income.add(movement.amount());
            }
            lowest = lowest.min(running);
        }
        if (!payFirst) {
            running = running.subtract(payment);
            lowest = lowest.min(running);
        }
        return new Result(balance, payment, bills, income, lowest, running);
    }
}
