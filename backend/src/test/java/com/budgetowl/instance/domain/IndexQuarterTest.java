package com.budgetowl.instance.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IndexQuarterTest {

    @Test
    void a_day_falls_in_its_calendar_quarter_which_ends_on_its_last_day() {
        assertThat(IndexQuarter.of(LocalDate.of(2026, 3, 31))).isEqualTo(new IndexQuarter(2026, 1));
        assertThat(IndexQuarter.of(LocalDate.of(2026, 4, 1))).isEqualTo(new IndexQuarter(2026, 2));
        assertThat(new IndexQuarter(2026, 3).lastDay()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(new IndexQuarter(2026, 4).lastDay()).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    void quarters_order_by_year_then_quarter_and_read_as_the_api_writes_them() {
        assertThat(new IndexQuarter(2026, 1).isAfter(new IndexQuarter(2025, 4))).isTrue();
        assertThat(new IndexQuarter(2025, 4).isFollowedBy(new IndexQuarter(2026, 1))).isTrue();
        assertThat(new IndexQuarter(2025, 3).isFollowedBy(new IndexQuarter(2026, 1))).isFalse();
        assertThat(new IndexQuarter(2026, 3)).hasToString("2026-Q3");
    }

    @Test
    void a_quarter_out_of_range_is_refused() {
        assertThatThrownBy(() -> new IndexQuarter(2026, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexQuarter(1969, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
