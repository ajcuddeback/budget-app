package com.budgetowl.asset.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The arithmetic of a holding's entries: what it held on a date, and whether it ever went below
 * zero. Pure, so the rule that decides whether an entry is allowed is testable without a database.
 *
 * <p>Entries on one date are taken together: a Sold and a Bought on the same day net out, whatever
 * order they were entered in, because a date is all the household said.
 */
public final class MetalMovements {

    private MetalMovements() {}

    /** A signed change to the quantity, from a date: plus for Bought, minus for Sold. */
    public record Movement(LocalDate date, BigDecimal signed) {}

    /** The sum of every movement: the holding's current quantity. */
    public static BigDecimal total(List<Movement> movements) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Movement movement : movements) {
            sum = sum.add(movement.signed());
        }
        return sum;
    }

    /**
     * The first day a holding would end below zero, and by how much: {@code amount} is above zero,
     * the quantity missing at the end of that day.
     */
    public record Shortfall(LocalDate date, BigDecimal amount) {}

    /** The first date on which the running quantity is below zero, if there is one. */
    public static Optional<Shortfall> firstShortfall(List<Movement> movements) {
        List<Movement> ordered = new ArrayList<>(movements);
        ordered.sort(Comparator.comparing(Movement::date));
        BigDecimal running = BigDecimal.ZERO;
        for (int i = 0; i < ordered.size(); i++) {
            running = running.add(ordered.get(i).signed());
            boolean endOfDay =
                    i + 1 == ordered.size()
                            || !ordered.get(i + 1).date().equals(ordered.get(i).date());
            if (endOfDay && running.signum() < 0) {
                return Optional.of(new Shortfall(ordered.get(i).date(), running.negate()));
            }
        }
        return Optional.empty();
    }

    /**
     * A holding's quantity over time, built once and asked many times: the running total at the end
     * of each date that has a movement, so a value history costs a binary search a point and not a
     * pass over every entry.
     */
    public static final class Timeline {

        private final List<LocalDate> dates = new ArrayList<>();
        private final List<BigDecimal> running = new ArrayList<>();

        public Timeline(List<Movement> movements) {
            List<Movement> ordered = new ArrayList<>(movements);
            ordered.sort(Comparator.comparing(Movement::date));
            BigDecimal sum = BigDecimal.ZERO;
            for (Movement movement : ordered) {
                sum = sum.add(movement.signed());
                if (!dates.isEmpty() && dates.getLast().equals(movement.date())) {
                    running.set(running.size() - 1, sum);
                } else {
                    dates.add(movement.date());
                    running.add(sum);
                }
            }
        }

        /** The first date anything was held, if the holding has any entry at all. */
        public Optional<LocalDate> firstDate() {
            return dates.isEmpty() ? Optional.empty() : Optional.of(dates.getFirst());
        }

        /** What was held at the end of {@code day}; zero before the first entry. */
        public BigDecimal on(LocalDate day) {
            int low = 0;
            int high = dates.size() - 1;
            int found = -1;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                if (dates.get(middle).isAfter(day)) {
                    high = middle - 1;
                } else {
                    found = middle;
                    low = middle + 1;
                }
            }
            return found < 0 ? BigDecimal.ZERO : running.get(found);
        }
    }

    /**
     * What was held at the end of {@code day}: every movement dated on or before it.
     *
     * @param ascending the movements, oldest date first
     */
    public static BigDecimal on(LocalDate day, List<Movement> ascending) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Movement movement : ascending) {
            if (movement.date().isAfter(day)) {
                break;
            }
            sum = sum.add(movement.signed());
        }
        return sum;
    }
}
