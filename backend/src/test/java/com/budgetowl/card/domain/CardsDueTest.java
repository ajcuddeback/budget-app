package com.budgetowl.card.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * When a card is asked about in the weekly check-in, and since when a payment answers it
 * (docs/features/money-flow.md, "Pay a card"): due within a week either way, paid since the last
 * statement day or, with none, since the start of the month before the due date. The month-end days
 * are where it goes wrong.
 */
class CardsDueTest {

    private static LocalDate on(String date) {
        return LocalDate.parse(date);
    }

    // ------------------------------------------------------------------ the due date near today

    @Test
    void a_due_date_within_seven_days_either_way_is_found() {
        assertThat(CardsDue.dueDateNear(on("2026-12-03"), 10)).contains(on("2026-12-10"));
        assertThat(CardsDue.dueDateNear(on("2026-12-03"), 3)).contains(on("2026-12-03"));
        assertThat(CardsDue.dueDateNear(on("2026-12-03"), 27)).contains(on("2026-11-27"));
    }

    @Test
    void eight_days_either_way_is_not() {
        assertThat(CardsDue.dueDateNear(on("2026-12-03"), 11)).isEmpty();
        assertThat(CardsDue.dueDateNear(on("2026-12-03"), 25)).isEmpty();
    }

    @Test
    void the_window_edges_are_included() {
        assertThat(CardsDue.dueDateNear(on("2026-12-15"), 22)).contains(on("2026-12-22"));
        assertThat(CardsDue.dueDateNear(on("2026-12-15"), 8)).contains(on("2026-12-08"));
    }

    @Test
    void a_due_day_of_the_31st_is_the_last_day_of_a_shorter_month() {
        // 28 February in a common year, so 24 February looks four days ahead.
        assertThat(CardsDue.dueDateNear(on("2026-02-24"), 31)).contains(on("2026-02-28"));
        // 29 February in a leap year.
        assertThat(CardsDue.dueDateNear(on("2028-02-24"), 31)).contains(on("2028-02-29"));
        // 30 April.
        assertThat(CardsDue.dueDateNear(on("2026-04-25"), 31)).contains(on("2026-04-30"));
        // And it is the 28th of February that fell three days ago on the 3rd of March.
        assertThat(CardsDue.dueDateNear(on("2026-03-03"), 31)).contains(on("2026-02-28"));
    }

    @Test
    void the_window_crosses_a_month_and_a_year_end() {
        assertThat(CardsDue.dueDateNear(on("2026-12-29"), 3)).contains(on("2027-01-03"));
        assertThat(CardsDue.dueDateNear(on("2027-01-02"), 30)).contains(on("2026-12-30"));
        assertThat(CardsDue.dueDateNear(on("2026-03-30"), 31)).contains(on("2026-03-31"));
        assertThat(CardsDue.dueDateNear(on("2026-05-01"), 31)).contains(on("2026-04-30"));
    }

    // ----------------------------------------------------------------------- paid since when

    @Test
    void with_no_statement_day_a_payment_counts_from_the_start_of_the_month_before_the_due_date() {
        assertThat(CardsDue.paidSince(on("2026-12-10"), on("2026-12-05"), null))
                .isEqualTo(on("2026-11-01"));
        assertThat(CardsDue.paidSince(on("2027-01-03"), on("2026-12-29"), null))
                .isEqualTo(on("2026-12-01"));
        assertThat(CardsDue.paidSince(on("2026-03-31"), on("2026-03-30"), null))
                .isEqualTo(on("2026-02-01"));
    }

    @Test
    void with_a_statement_day_a_payment_counts_from_the_last_statement_before_the_due_date() {
        // Statement on the 5th, due on the 28th: the statement of the 5th.
        assertThat(CardsDue.paidSince(on("2026-12-28"), on("2026-12-26"), 5))
                .isEqualTo(on("2026-12-05"));
        // Statement on the 25th, due on the 15th: the statement of the month before.
        assertThat(CardsDue.paidSince(on("2026-12-15"), on("2026-12-13"), 25))
                .isEqualTo(on("2026-11-25"));
    }

    @Test
    void a_due_date_that_has_passed_is_judged_by_the_statement_before_it() {
        // Due on the 3rd, asked on the 8th, statement on the 5th: the 5th has come since, and
        // a payment on the 2nd (on time) must still answer the question.
        assertThat(CardsDue.paidSince(on("2026-12-03"), on("2026-12-08"), 5))
                .isEqualTo(on("2026-11-05"));
    }

    @Test
    void a_statement_that_has_not_come_yet_is_not_the_one_that_matters() {
        // Due on the 3rd of January and a statement on the 30th: asked on the 28th of December,
        // the 30th is still ahead, so the 30th of November is the statement in question.
        assertThat(CardsDue.paidSince(on("2027-01-03"), on("2026-12-28"), 30))
                .isEqualTo(on("2026-11-30"));
    }

    @Test
    void a_statement_day_past_the_end_of_a_month_is_its_last_day() {
        // Statement on the 31st, due on the 20th of March: the 28th of February.
        assertThat(CardsDue.paidSince(on("2026-03-20"), on("2026-03-18"), 31))
                .isEqualTo(on("2026-02-28"));
        // Due on the 5th of May: the 30th of April.
        assertThat(CardsDue.paidSince(on("2026-05-05"), on("2026-05-03"), 31))
                .isEqualTo(on("2026-04-30"));
    }

    // ---------------------------------------------------------------------- the next due date

    @Test
    void the_next_due_date_is_today_or_the_next_one() {
        assertThat(CardsDue.nextDueDate(on("2026-12-03"), 3)).isEqualTo(on("2026-12-03"));
        assertThat(CardsDue.nextDueDate(on("2026-12-03"), 2)).isEqualTo(on("2027-01-02"));
        assertThat(CardsDue.nextDueDate(on("2026-01-31"), 31)).isEqualTo(on("2026-01-31"));
        assertThat(CardsDue.nextDueDate(on("2026-02-01"), 31)).isEqualTo(on("2026-02-28"));
        assertThat(CardsDue.nextDueDate(on("2026-02-28"), 31)).isEqualTo(on("2026-02-28"));
        assertThat(CardsDue.nextDueDate(on("2026-03-01"), 31)).isEqualTo(on("2026-03-31"));
    }
}
