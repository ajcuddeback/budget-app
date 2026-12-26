package com.budgetowl.api;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What one consumer must see after a money action, as a value a table can hold (#176): {@link
 * #unchanged()} or a list of figures that move, every other figure of the consumer staying put.
 * Nothing is implied: a cell nobody filled in does not compile into a pass.
 */
public final class MoneyExpectation {

    /** One figure's change. */
    public sealed interface Check {

        String key();

        /** Null when it holds; otherwise why not. */
        String failure(String before, String after);
    }

    /** A number that moves by exactly this much. */
    public record Delta(String key, BigDecimal by) implements Check {
        @Override
        public String failure(String before, String after) {
            BigDecimal moved = number(after).subtract(number(before));
            return moved.compareTo(by) == 0 ? null : "moved by " + moved + ", expected " + by;
        }
    }

    /** A figure that becomes exactly this. */
    public record Becomes(String key, String value) implements Check {
        @Override
        public String failure(String before, String after) {
            return Objects.equals(after, value) ? null : "is " + after + ", expected " + value;
        }
    }

    /** A number that goes down, or up, by an amount the arithmetic decides. */
    public record Direction(String key, int sign) implements Check {
        @Override
        public String failure(String before, String after) {
            int moved = number(after).compareTo(number(before));
            return moved == sign
                    ? null
                    : "went " + (moved < 0 ? "down" : moved > 0 ? "up" : "nowhere");
        }
    }

    /** A figure that changes, to something the arithmetic decides. */
    public record Changes(String key) implements Check {
        @Override
        public String failure(String before, String after) {
            return Objects.equals(before, after) ? "did not change" : null;
        }
    }

    private final List<Check> checks;

    private MoneyExpectation(List<Check> checks) {
        this.checks = List.copyOf(checks);
    }

    /** Nothing this consumer shows moves. A statement, not a default. */
    public static MoneyExpectation unchanged() {
        return new MoneyExpectation(List.of());
    }

    /** These figures move as stated; every other figure the consumer shows stays put. */
    public static MoneyExpectation moves(Check... checks) {
        if (checks.length == 0) {
            throw new IllegalArgumentException("say unchanged() for a consumer that does not move");
        }
        return new MoneyExpectation(List.of(checks));
    }

    public static Check delta(String key, String by) {
        return new Delta(key, new BigDecimal(by));
    }

    public static Check becomes(String key, String value) {
        return new Becomes(key, value);
    }

    public static Check lower(String key) {
        return new Direction(key, -1);
    }

    public static Check higher(String key) {
        return new Direction(key, 1);
    }

    public static Check changes(String key) {
        return new Changes(key);
    }

    /** Every way the consumer's figures break the expectation; empty when it holds. */
    public List<String> failures(Map<String, String> before, Map<String, String> after) {
        List<String> failures = new ArrayList<>();
        Set<String> checked = new HashSet<>();
        for (Check check : checks) {
            checked.add(check.key());
            String failure = check.failure(before.get(check.key()), after.get(check.key()));
            if (failure != null) {
                failures.add(check.key() + " " + failure);
            }
        }
        Set<String> keys = new HashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String key : keys) {
            if (!checked.contains(key) && !Objects.equals(before.get(key), after.get(key))) {
                failures.add(key + " changed from " + before.get(key) + " to " + after.get(key));
            }
        }
        return failures;
    }

    private static BigDecimal number(String text) {
        return text == null ? BigDecimal.ZERO : new BigDecimal(text);
    }

    @Override
    public String toString() {
        return checks.isEmpty() ? "unchanged()" : "moves" + checks;
    }
}
