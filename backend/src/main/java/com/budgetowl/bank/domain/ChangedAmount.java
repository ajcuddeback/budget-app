package com.budgetowl.bank.domain;

import com.budgetowl.imports.domain.CardPaymentText;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * "Same one?" when the bank's amount is not the one typed (docs/features/bank-connections.md rule
 * 22a): a tip added to a dinner, a fuel hold that settled lower. Plain Java with no database.
 *
 * <p>A bank row and a recorded row are <b>close</b> when they are in the same direction, at most
 * {@value #WINDOW_DAYS} days apart, the bank's amount is within {@link #MOST_CHANGE} (25%) of the
 * recorded one, <b>and the payee matches</b>. An amount alone never makes a question here: two
 * different $40 dinners a week apart are common, a dinner whose payee also matches is not.
 *
 * <ul>
 *   <li><b>5 days:</b> SimpleFIN's own guidance is that a pending charge usually posts within about
 *       5 days, and a tip or a hold only changes when it posts. Tier 2's 3 days stays for an exact
 *       amount and comes first.
 *   <li><b>25%:</b> a generous restaurant tip is 20 to 25%. Past that the change is no longer a tip
 *       or a settling hold but likely another purchase at the same place.
 * </ul>
 *
 * <p>Matching is one to one, closest first: fewest days apart, then the smallest change, then the
 * earlier row and the earlier candidate.
 */
public final class ChangedAmount {

    public static final int WINDOW_DAYS = 5;

    /** The most the bank's amount may differ from the recorded one, as a share of the recorded. */
    public static final BigDecimal MOST_CHANGE = new BigDecimal("0.25");

    /**
     * The shortest payee key that may be found inside a longer one ("BP" in "BP 1234 MAPLETON").
     */
    private static final int SHORTEST_KEY = 2;

    private ChangedAmount() {}

    /** Same direction, within the window, and within 25% of the recorded amount. */
    public static boolean close(
            LocalDate bankDate,
            BigDecimal bankAmount,
            LocalDate recordedDate,
            BigDecimal recorded) {
        if (bankAmount.signum() == 0
                || recorded.signum() == 0
                || bankAmount.signum() != recorded.signum()) {
            return false;
        }
        if (Math.abs(ChronoUnit.DAYS.between(recordedDate, bankDate)) > WINDOW_DAYS) {
            return false;
        }
        BigDecimal change = bankAmount.subtract(recorded).abs();
        return change.compareTo(recorded.abs().multiply(MOST_CHANGE)) <= 0;
    }

    /**
     * Whether the recorded row's payee is the bank's: the same words once file import's card-rule
     * folding has removed punctuation, case and long numbers, one name found whole inside the other
     * ("Olive Garden" in "OLIVE GARDEN #1234 MAPLETON FL"). A row with no payee never matches.
     *
     * @param bankNames the bank's payee text and, where a rule renames it, the rule's name
     */
    public static boolean payeeMatches(Collection<String> bankNames, String recordedPayee) {
        return keysMatch(keys(bankNames), CardPaymentText.normalise(recordedPayee));
    }

    /** The folded form each name is compared in; names that fold to nothing are dropped. */
    private static List<String> keys(Collection<String> names) {
        return names.stream()
                .filter(Objects::nonNull)
                .map(CardPaymentText::normalise)
                .filter(Objects::nonNull)
                .toList();
    }

    private static boolean keysMatch(List<String> bankKeys, String mine) {
        if (mine == null) {
            return false;
        }
        for (String theirs : bankKeys) {
            boolean theirsShorter = theirs.length() <= mine.length();
            String shorter = theirsShorter ? theirs : mine;
            String longer = theirsShorter ? mine : theirs;
            if (shorter.equals(longer)
                    || shorter.length() >= SHORTEST_KEY
                            && CardPaymentText.containsWords(longer, shorter)) {
                return true;
            }
        }
        return false;
    }

    /** A bank row waiting for a match. */
    public record Bank(int position, LocalDate date, BigDecimal amount, List<String> names) {

        public Bank {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(amount, "amount");
            names = names.stream().filter(Objects::nonNull).toList();
        }

        /** A copy: the record's list is not the caller's to change. */
        @Override
        public List<String> names() {
            return List.copyOf(names);
        }

        @Override
        public String toString() {
            return "Bank[" + position + "]";
        }
    }

    /** A recorded row that may be the same one. */
    public record Recorded(int position, LocalDate date, BigDecimal amount, String payeeName) {

        public Recorded {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(amount, "amount");
        }

        @Override
        public String toString() {
            return "Recorded[" + position + "]";
        }
    }

    private record Pair(int bank, int recorded, long days, BigDecimal change) {}

    /**
     * @param rows in the order ties are broken in
     * @param candidates in the order ties are broken in; none already matched elsewhere
     * @return each matched bank row's position to its candidate's
     */
    public static Map<Integer, Integer> match(List<Bank> rows, List<Recorded> candidates) {
        Map<LocalDate, List<Integer>> byDate = new HashMap<>();
        for (int index = 0; index < candidates.size(); index++) {
            byDate.computeIfAbsent(candidates.get(index).date(), key -> new ArrayList<>())
                    .add(index);
        }
        // Folded once each, not once a pair: a busy week compares many pairs.
        List<String> recordedKeys = new ArrayList<>(candidates.size());
        candidates.forEach(one -> recordedKeys.add(CardPaymentText.normalise(one.payeeName())));
        List<Pair> pairs = new ArrayList<>();
        for (int row = 0; row < rows.size(); row++) {
            Bank bank = rows.get(row);
            List<String> bankKeys = keys(bank.names());
            if (bankKeys.isEmpty()) {
                continue;
            }
            for (int offset = -WINDOW_DAYS; offset <= WINDOW_DAYS; offset++) {
                for (int index : byDate.getOrDefault(bank.date().plusDays(offset), List.of())) {
                    Recorded recorded = candidates.get(index);
                    if (close(bank.date(), bank.amount(), recorded.date(), recorded.amount())
                            && keysMatch(bankKeys, recordedKeys.get(index))) {
                        pairs.add(
                                new Pair(
                                        row,
                                        index,
                                        Math.abs(offset),
                                        bank.amount().subtract(recorded.amount()).abs()));
                    }
                }
            }
        }
        pairs.sort(
                Comparator.comparingLong(Pair::days)
                        .thenComparing(Pair::change)
                        .thenComparingInt(Pair::bank)
                        .thenComparingInt(Pair::recorded));
        Map<Integer, Integer> matched = new HashMap<>();
        Set<Integer> answered = new HashSet<>();
        Set<Integer> taken = new HashSet<>();
        for (Pair pair : pairs) {
            if (answered.contains(pair.bank()) || taken.contains(pair.recorded())) {
                continue;
            }
            matched.put(
                    rows.get(pair.bank()).position(), candidates.get(pair.recorded()).position());
            answered.add(pair.bank());
            taken.add(pair.recorded());
        }
        return matched;
    }
}
