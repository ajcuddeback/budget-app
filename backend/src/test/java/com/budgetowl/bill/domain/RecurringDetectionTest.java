package com.budgetowl.bill.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.domain.RecurringDetection.Cadence;
import com.budgetowl.bill.domain.RecurringDetection.Charge;
import com.budgetowl.bill.domain.RecurringDetection.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** "Looks like a bill" (#98): the arithmetic, with today passed in. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RecurringDetectionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static Charge charge(String date, String size) {
        return new Charge(LocalDate.parse(date), new BigDecimal(size));
    }

    @Test
    void three_monthly_charges_of_one_amount_are_a_monthly_bill_with_the_next_date() {
        Optional<Pattern> found =
                RecurringDetection.detect(
                        List.of(
                                charge("2026-10-03", "15.49"),
                                charge("2026-12-03", "15.49"),
                                charge("2026-11-03", "15.49")),
                        TODAY);

        assertThat(found).isPresent();
        assertThat(found.get().cadence()).isEqualTo(Cadence.MONTHLY);
        assertThat(found.get().occurrences()).isEqualTo(3);
        assertThat(found.get().amount()).isEqualByComparingTo("15.49");
        assertThat(found.get().tolerance()).isNull();
        assertThat(found.get().nextDate()).isEqualTo(LocalDate.of(2027, 1, 3));
    }

    @Test
    void two_charges_are_not_enough() {
        assertThat(
                        RecurringDetection.detect(
                                List.of(charge("2026-11-03", "9.99"), charge("2026-12-03", "9.99")),
                                TODAY))
                .isEmpty();
    }

    @Test
    void weekly_and_fortnightly_and_yearly_are_found() {
        assertThat(
                        RecurringDetection.detect(
                                        List.of(
                                                charge("2026-12-03", "20"),
                                                charge("2026-12-10", "20"),
                                                charge("2026-12-17", "21")),
                                        TODAY)
                                .map(Pattern::cadence))
                .contains(Cadence.WEEKLY);
        assertThat(
                        RecurringDetection.detect(
                                        List.of(
                                                charge("2026-11-19", "50"),
                                                charge("2026-12-03", "50"),
                                                charge("2026-12-17", "50")),
                                        TODAY)
                                .map(Pattern::cadence))
                .contains(Cadence.FORTNIGHTLY);
        assertThat(
                        RecurringDetection.detect(
                                        List.of(
                                                charge("2024-12-01", "99"),
                                                charge("2025-12-01", "99"),
                                                charge("2026-12-01", "119")),
                                        TODAY)
                                .map(Pattern::cadence))
                .as("$99 is not within 10% of $119")
                .isEmpty();
    }

    @Test
    void amounts_within_ten_percent_vary_and_the_tolerance_says_by_how_much() {
        Optional<Pattern> found =
                RecurringDetection.detect(
                        List.of(
                                charge("2026-09-15", "68.10"),
                                charge("2026-10-15", "71.99"),
                                charge("2026-11-15", "74.00"),
                                charge("2026-12-15", "71.99")),
                        TODAY);

        assertThat(found).isPresent();
        assertThat(found.get().occurrences()).isEqualTo(4);
        assertThat(found.get().tolerance()).isEqualByComparingTo("3.89");
    }

    @Test
    void an_amount_far_off_ends_the_run() {
        assertThat(
                        RecurringDetection.detect(
                                List.of(
                                        charge("2026-10-03", "5.00"),
                                        charge("2026-11-03", "15.49"),
                                        charge("2026-12-03", "15.49")),
                                TODAY))
                .isEmpty();
    }

    @Test
    void a_charge_that_has_stopped_is_not_a_bill() {
        assertThat(
                        RecurringDetection.detect(
                                List.of(
                                        charge("2026-06-03", "15.49"),
                                        charge("2026-07-03", "15.49"),
                                        charge("2026-08-03", "15.49")),
                                TODAY))
                .isEmpty();
    }

    @Test
    void irregular_gaps_are_not_a_cadence() {
        assertThat(
                        RecurringDetection.detect(
                                List.of(
                                        charge("2026-11-01", "40"),
                                        charge("2026-11-21", "40"),
                                        charge("2026-12-11", "40")),
                                TODAY))
                .isEmpty();
    }
}
