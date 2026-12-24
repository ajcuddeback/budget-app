package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The three steps and the switch (#31 part 2). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UsageThresholdsTest {

    @ParameterizedTest(name = "{0} is {1}")
    @CsvSource({
        "0.0000, NONE",
        "0.3000, NONE",
        "0.3001, NOTE",
        "0.5000, NOTE",
        "0.5001, WARNING",
        "0.9000, WARNING",
        "0.9001, HIGH",
        "1.2500, HIGH"
    })
    void each_level_starts_strictly_above_its_threshold(String utilization, UsageLevel level) {
        assertThat(UsageThresholds.DEFAULTS.levelOf(new BigDecimal(utilization))).isEqualTo(level);
    }

    @Test
    void switched_off_nothing_is_ever_above_a_threshold() {
        UsageThresholds off = new UsageThresholds(false, 30, 50, 90);

        assertThat(off.levelOf(new BigDecimal("0.9500"))).isEqualTo(UsageLevel.NONE);
        assertThat(off.levelOf(new BigDecimal("1.5000"))).isEqualTo(UsageLevel.NONE);
    }

    @Test
    void moved_thresholds_move_the_levels() {
        UsageThresholds strict = new UsageThresholds(true, 10, 20, 30);

        assertThat(strict.levelOf(new BigDecimal("0.1500"))).isEqualTo(UsageLevel.NOTE);
        assertThat(strict.levelOf(new BigDecimal("0.2500"))).isEqualTo(UsageLevel.WARNING);
        assertThat(strict.levelOf(new BigDecimal("0.3500"))).isEqualTo(UsageLevel.HIGH);
        assertThat(strict.percentOf(UsageLevel.WARNING)).isEqualTo(20);
        assertThat(strict.percentOf(UsageLevel.NONE)).isNull();
    }

    @ParameterizedTest(name = "{0}, {1}, {2}")
    @CsvSource({"0, 50, 90", "50, 50, 90", "30, 90, 50", "30, 50, 101", "60, 50, 90"})
    void thresholds_out_of_order_or_out_of_range_are_refused(int note, int warning, int high) {
        assertThatThrownBy(() -> new UsageThresholds(true, note, warning, high))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
