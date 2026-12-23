package com.budgetowl.advice.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.advice.domain.InterestEstimate.Carried;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * About how much interest a card's balance would cost by its due date (#31): its APR over the
 * balance's average age, weighted by what each unpaid item still owes.
 */
class InterestEstimateTest {

    private static final LocalDate DUE = LocalDate.parse("2027-01-15");

    private static Carried item(String date, String owed) {
        return new Carried(LocalDate.parse(date), new BigDecimal(owed));
    }

    @Test
    void the_age_is_weighted_by_what_each_item_owes_and_the_arithmetic_is_whole() {
        // 1,000 for 46 days and 240 for 31 days: (46,000 + 7,440) / 1,240 = 43.1 -> 43 days.
        InterestEstimate estimate =
                InterestEstimate.of(
                        new BigDecimal("1240.00"),
                        new BigDecimal("24.99"),
                        List.of(item("2026-11-30", "1000.00"), item("2026-12-15", "240.00")),
                        DUE);

        assertThat(estimate.days()).isEqualTo(43);
        // 1,240 × 24.99% × 43 / 365 = 36.51 -> about 37.
        assertThat(estimate.interest()).isEqualByComparingTo("37");
    }

    @Test
    void a_balance_no_item_explains_counts_as_one_statement_old() {
        InterestEstimate estimate =
                InterestEstimate.of(
                        new BigDecimal("1000.00"), new BigDecimal("20"), List.of(), DUE);

        assertThat(estimate.days()).isEqualTo(InterestEstimate.UNKNOWN_AGE_DAYS);
        // 1,000 × 20% × 30 / 365 = 16.44 -> about 16.
        assertThat(estimate.interest()).isEqualByComparingTo("16");
    }

    @Test
    void an_item_dated_on_the_due_date_counts_one_day() {
        InterestEstimate estimate =
                InterestEstimate.of(
                        new BigDecimal("100"),
                        new BigDecimal("36.5"),
                        List.of(item("2027-01-15", "100")),
                        DUE);

        assertThat(estimate.days()).isEqualTo(1);
        assertThat(estimate.interest()).isEqualByComparingTo("0");
    }

    @Test
    void a_card_that_owes_nothing_has_no_estimate() {
        assertThatThrownBy(
                        () ->
                                InterestEstimate.of(
                                        BigDecimal.ZERO, new BigDecimal("20"), List.of(), DUE))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
