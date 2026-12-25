package com.budgetowl.investmove.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MoneyMovedTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 1);

    private static MoneyMoved.Move on(LocalDate date, String signed) {
        return new MoneyMoved.Move(date, new BigDecimal(signed));
    }

    @Test
    void a_contribution_is_not_growth() {
        MoneyMoved.Summary summary =
                MoneyMoved.over(
                        START,
                        END,
                        new BigDecimal("10000"),
                        new BigDecimal("10500"),
                        List.of(on(START.plusDays(3), "-500")));

        assertThat(summary.putIn()).isEqualByComparingTo("500");
        assertThat(summary.takenOut()).isEqualByComparingTo("0");
        assertThat(summary.growth()).isEqualByComparingTo("0");
    }

    @Test
    void a_withdrawal_is_not_a_loss_and_the_market_is_what_is_left() {
        MoneyMoved.Summary summary =
                MoneyMoved.over(
                        START,
                        END,
                        new BigDecimal("10000"),
                        new BigDecimal("10650"),
                        List.of(on(START.plusDays(1), "-1000"), on(START.plusDays(2), "100")));

        assertThat(summary.putIn()).isEqualByComparingTo("1000");
        assertThat(summary.takenOut()).isEqualByComparingTo("100");
        assertThat(summary.growth())
                .as("10650 − 10000 − (1000 − 100)")
                .isEqualByComparingTo("-250");
    }

    @Test
    void a_fall_reads_as_negative_growth() {
        MoneyMoved.Summary summary =
                MoneyMoved.over(
                        START, END, new BigDecimal("1000"), new BigDecimal("900"), List.of());

        assertThat(summary.growth()).isEqualByComparingTo("-100");
    }

    @Test
    void money_moved_on_the_first_day_is_in_the_starting_value_and_after_the_end_is_not_yet() {
        MoneyMoved.Summary summary =
                MoneyMoved.over(
                        START,
                        END,
                        new BigDecimal("1500"),
                        new BigDecimal("1600"),
                        List.of(
                                on(START, "-500"),
                                on(END, "-20"),
                                on(END.plusDays(1), "-999"),
                                on(START.minusDays(5), "-7")));

        assertThat(summary.putIn()).isEqualByComparingTo("20");
        assertThat(summary.growth()).isEqualByComparingTo("80");
    }

    @Test
    void without_a_value_at_either_end_there_is_no_growth_to_show() {
        assertThat(MoneyMoved.over(START, END, null, BigDecimal.ONE, List.of()).growth()).isNull();
        assertThat(MoneyMoved.over(START, END, BigDecimal.ONE, null, List.of()).growth()).isNull();
    }

    @Test
    void nothing_is_printed() {
        assertThat(on(START, "-5").toString()).doesNotContain("5.");
        assertThat(
                        MoneyMoved.over(START, END, BigDecimal.TEN, BigDecimal.TEN, List.of())
                                .toString())
                .isEqualTo("Summary[redacted]");
    }

    @Test
    void a_move_prints_its_day_and_never_its_amount() {
        MoneyMoved.Move move = on(END, "-4321.09");
        assertThat(move.toString()).contains("2026-12-01").doesNotContain("4321.09");
    }
}
