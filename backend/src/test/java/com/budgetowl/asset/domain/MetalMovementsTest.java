package com.budgetowl.asset.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.asset.domain.MetalMovements.Shortfall;
import com.budgetowl.asset.domain.MetalMovements.Timeline;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalMovementsTest {

    private static final LocalDate JAN = LocalDate.of(2026, 1, 10);
    private static final LocalDate FEB = LocalDate.of(2026, 2, 10);
    private static final LocalDate MAR = LocalDate.of(2026, 3, 10);

    private static Movement bought(LocalDate date, String quantity) {
        return new Movement(date, new BigDecimal(quantity));
    }

    private static Movement sold(LocalDate date, String quantity) {
        return new Movement(date, new BigDecimal(quantity).negate());
    }

    @Test
    void bought_adds_and_sold_subtracts() {
        assertThat(MetalMovements.total(List.of(bought(JAN, "10"), sold(FEB, "3.5"))))
                .isEqualByComparingTo("6.5");
    }

    @Test
    void selling_what_was_not_yet_bought_goes_below_zero_on_that_date() {
        assertThat(MetalMovements.firstShortfall(List.of(sold(JAN, "1"), bought(FEB, "10"))))
                .contains(new Shortfall(JAN, new BigDecimal("1")));
    }

    @Test
    void the_shortfall_is_what_is_missing_at_the_end_of_that_day_not_the_sale() {
        Shortfall shortfall =
                MetalMovements.firstShortfall(
                                List.of(bought(JAN, "10"), sold(FEB, "12.5"), bought(FEB, "0.25")))
                        .orElseThrow();

        assertThat(shortfall.date()).isEqualTo(FEB);
        assertThat(shortfall.amount()).isEqualByComparingTo("2.25");
    }

    @Test
    void selling_everything_is_zero_and_allowed() {
        assertThat(MetalMovements.firstShortfall(List.of(bought(JAN, "10"), sold(FEB, "10"))))
                .isEmpty();
    }

    @Test
    void the_first_date_it_goes_negative_is_reported_whatever_order_entries_arrive_in() {
        List<Movement> shuffled = List.of(sold(MAR, "9"), bought(JAN, "10"), sold(FEB, "2"));

        assertThat(MetalMovements.firstShortfall(shuffled))
                .contains(new Shortfall(MAR, new BigDecimal("1")));
    }

    @Test
    void entries_on_one_date_net_out_in_either_order() {
        assertThat(MetalMovements.firstShortfall(List.of(sold(JAN, "5"), bought(JAN, "5"))))
                .isEmpty();
        assertThat(MetalMovements.firstShortfall(List.of(sold(JAN, "5"), bought(JAN, "4"))))
                .contains(new Shortfall(JAN, new BigDecimal("1")));
    }

    @Test
    void a_timeline_is_zero_before_the_first_entry_and_steps_on_each_date() {
        Timeline timeline =
                new Timeline(List.of(sold(MAR, "4"), bought(JAN, "10"), bought(FEB, "2.5")));

        assertThat(timeline.firstDate()).contains(JAN);
        assertThat(timeline.on(JAN.minusDays(1))).isEqualByComparingTo("0");
        assertThat(timeline.on(JAN)).isEqualByComparingTo("10");
        assertThat(timeline.on(FEB.minusDays(1))).isEqualByComparingTo("10");
        assertThat(timeline.on(FEB)).isEqualByComparingTo("12.5");
        assertThat(timeline.on(MAR)).isEqualByComparingTo("8.5");
        assertThat(timeline.on(MAR.plusYears(5))).isEqualByComparingTo("8.5");
    }

    @Test
    void a_timeline_of_one_date_with_two_entries_counts_both() {
        Timeline timeline = new Timeline(List.of(bought(JAN, "10"), sold(JAN, "4")));

        assertThat(timeline.on(JAN)).isEqualByComparingTo("6");
    }

    @Test
    void an_empty_timeline_holds_nothing_and_has_no_first_date() {
        Timeline timeline = new Timeline(List.of());

        assertThat(timeline.firstDate()).isEmpty();
        assertThat(timeline.on(JAN)).isEqualByComparingTo("0");
    }
}
