package com.budgetowl.imports.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One-to-one matching of statement rows to ledger rows of an equal amount within some days, closest
 * date first, then the earlier row, then the earlier candidate (the choice tier 2 makes, in {@code
 * ImportClassifier}). Used for the two pairings of rule 13: a bank line to the card's own row, and
 * a card's row to the bank's.
 *
 * <p>Bounded the way tier 2 is: there are only {@code days + 1} distances, and within one (amount,
 * date) list the candidate taken is always the lowest one not yet taken, so a pointer per list
 * replaces searching. O(rows + candidates), never rows times candidates.
 */
public final class NearestMatcher {

    /** One side's row: its position in whatever list it came from, its date and its amount. */
    public record Item(int position, LocalDate date, BigDecimal amount) {

        @Override
        public String toString() {
            return "Item[" + position + "]";
        }
    }

    private NearestMatcher() {}

    /**
     * @param rows in the order ties are broken in
     * @param candidates in the order ties are broken in
     * @return each matched row's {@link Item#position} to its candidate's
     */
    public static Map<Integer, Integer> match(List<Item> rows, List<Item> candidates, int days) {
        Map<BigDecimal, Map<LocalDate, Lane>> lanes = new HashMap<>();
        for (Item candidate : candidates) {
            lanes.computeIfAbsent(candidate.amount().stripTrailingZeros(), key -> new HashMap<>())
                    .computeIfAbsent(candidate.date(), key -> new Lane())
                    .positions
                    .add(candidate.position());
        }
        Map<Integer, Integer> matched = new HashMap<>();
        Set<Integer> taken = new HashSet<>();
        for (int distance = 0; distance <= days; distance++) {
            for (Item row : rows) {
                if (taken.contains(row.position())) {
                    continue;
                }
                Map<LocalDate, Lane> byDate = lanes.get(row.amount().stripTrailingZeros());
                if (byDate == null) {
                    continue;
                }
                Lane before = byDate.get(row.date().minusDays(distance));
                Lane after = distance == 0 ? null : byDate.get(row.date().plusDays(distance));
                Lane lane = Lane.lower(before, after);
                if (lane == null) {
                    continue;
                }
                matched.put(row.position(), lane.take());
                taken.add(row.position());
            }
        }
        return matched;
    }

    private static final class Lane {

        private final List<Integer> positions = new ArrayList<>();
        private int next;

        boolean exhausted() {
            return next >= positions.size();
        }

        int head() {
            return positions.get(next);
        }

        int take() {
            return positions.get(next++);
        }

        static Lane lower(Lane first, Lane second) {
            Lane a = first == null || first.exhausted() ? null : first;
            Lane b = second == null || second.exhausted() ? null : second;
            if (a == null) {
                return b;
            }
            if (b == null) {
                return a;
            }
            return a.head() <= b.head() ? a : b;
        }
    }
}
