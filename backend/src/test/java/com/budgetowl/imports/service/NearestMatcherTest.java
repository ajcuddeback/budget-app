package com.budgetowl.imports.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.imports.service.NearestMatcher.Item;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The one-to-one match behind both pairings of rule 13: closest date first, then file order. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NearestMatcherTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    private static Item item(int position, int daysFromTheThird, String amount) {
        return new Item(position, DAY.plusDays(daysFromTheThird), new BigDecimal(amount));
    }

    @Test
    void the_closest_date_wins() {
        Map<Integer, Integer> matched =
                NearestMatcher.match(
                        List.of(item(0, 0, "300.00")),
                        List.of(item(0, 3, "300.00"), item(1, 1, "300.00"), item(2, -2, "300.00")),
                        3);

        assertThat(matched).containsExactly(Map.entry(0, 1));
    }

    @Test
    void a_candidate_is_taken_once_and_the_earlier_row_has_it() {
        Map<Integer, Integer> matched =
                NearestMatcher.match(
                        List.of(item(0, 0, "300.00"), item(1, 0, "300.00")),
                        List.of(item(0, 0, "300.00")),
                        3);

        assertThat(matched).containsExactly(Map.entry(0, 0));
    }

    @Test
    void a_nearer_row_beats_an_earlier_one_for_the_same_candidate() {
        Map<Integer, Integer> matched =
                NearestMatcher.match(
                        List.of(item(0, 2, "50.00"), item(1, 0, "50.00")),
                        List.of(item(0, 0, "50.00")),
                        3);

        assertThat(matched).containsExactly(Map.entry(1, 0));
    }

    @Test
    void amounts_are_compared_by_value_not_by_scale() {
        Map<Integer, Integer> matched =
                NearestMatcher.match(
                        List.of(item(0, 0, "300.0000")), List.of(item(0, 0, "300")), 3);

        assertThat(matched).containsExactly(Map.entry(0, 0));
    }

    @Test
    void nothing_matches_beyond_the_window_or_another_amount() {
        Map<Integer, Integer> matched =
                NearestMatcher.match(
                        List.of(item(0, 0, "300.00"), item(1, 0, "10.00")),
                        List.of(item(0, 4, "300.00"), item(1, 0, "10.01")),
                        3);

        assertThat(matched).isEmpty();
    }

    @Test
    @Timeout(20)
    void ten_thousand_rows_against_ten_thousand_candidates_is_quick() {
        List<Item> rows = new ArrayList<>();
        List<Item> candidates = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            rows.add(item(i, 0, "1.00"));
            candidates.add(item(i, 0, "1.00"));
        }

        assertThat(NearestMatcher.match(rows, candidates, 3)).hasSize(10_000);
    }
}
