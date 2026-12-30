package com.budgetowl.networth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The days a debt is counted on in the histories (ADR-0092). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CountedDaysTest {

    private static LocalDate d(String day) {
        return LocalDate.parse(day);
    }

    @Test
    void a_debt_in_the_plan_with_no_follower_counts_on_every_day() {
        assertThat(CountedDays.EVERY_DAY.countsOn(d("1900-01-01"))).isTrue();
        assertThat(CountedDays.until(null).countsOn(d("2026-12-30"))).isTrue();
    }

    @Test
    void a_removed_debt_counts_before_the_day_it_left_and_not_from_it() {
        CountedDays removed = CountedDays.until(d("2026-03-15"));

        assertThat(removed.countsOn(d("2026-03-14"))).isTrue();
        assertThat(removed.countsOn(d("2026-03-15"))).isFalse();
        assertThat(removed.countsOn(d("2026-12-30"))).isFalse();
    }

    @Test
    void a_followed_debt_stops_where_a_follower_still_in_the_plan_starts() {
        CountedDays followed =
                CountedDays.until(d("2026-06-01")).takenOverBetween(d("2026-03-01"), null);

        assertThat(followed.countsOn(d("2026-02-28"))).isTrue();
        assertThat(followed.countsOn(d("2026-03-01"))).isFalse();
        assertThat(followed.countsOn(d("2026-05-31"))).isFalse();
    }

    @Test
    void put_back_after_its_follower_left_it_counts_again_from_the_day_the_follower_left() {
        CountedDays putBack =
                CountedDays.EVERY_DAY.takenOverBetween(d("2026-03-01"), d("2026-07-10"));

        assertThat(putBack.countsOn(d("2026-02-28"))).isTrue();
        assertThat(putBack.countsOn(d("2026-03-01"))).isFalse();
        assertThat(putBack.countsOn(d("2026-07-09"))).isFalse();
        assertThat(putBack.countsOn(d("2026-07-10")))
                .as("the follower is not counted from the day it left, so this debt is")
                .isTrue();
    }

    @Test
    void two_followers_in_turn_each_take_their_own_span() {
        CountedDays twice =
                CountedDays.until(d("2026-11-01"))
                        .takenOverBetween(d("2026-03-01"), d("2026-05-01"))
                        .takenOverBetween(d("2026-09-01"), null);

        assertThat(twice.countsOn(d("2026-04-01"))).isFalse();
        assertThat(twice.countsOn(d("2026-06-01"))).isTrue();
        assertThat(twice.countsOn(d("2026-09-01"))).isFalse();
    }

    @Test
    void a_follower_that_left_the_day_it_started_takes_nothing_over() {
        CountedDays same = CountedDays.EVERY_DAY.takenOverBetween(d("2026-12-30"), d("2026-12-30"));

        assertThat(same.takenOver()).isEmpty();
        assertThat(same.countsOn(d("2026-12-30"))).isTrue();
    }

    @Test
    void a_span_cannot_end_before_it_starts() {
        assertThatThrownBy(() -> new CountedDays.Span(d("2026-03-01"), d("2026-02-01")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
