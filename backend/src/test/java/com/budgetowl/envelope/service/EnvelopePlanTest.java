package com.budgetowl.envelope.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.envelope.service.EnvelopeInputs.EnvelopeRow;
import com.budgetowl.envelope.service.EnvelopeInputs.SeriesRow;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * ADR-0064: what the month's envelopes were spent past their allocations, one rule per test.
 * Together with the allocated line, each envelope counts {@code max(allocated, spent)}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EnvelopePlanTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);

    @Test
    void an_overspent_envelope_adds_what_was_spent_past_its_allocation() {
        OverPlan over = EnvelopePlan.overPlan(inputs(row("Groceries", "400", "600", false)));

        assertThat(over.amount()).isEqualTo(gbp("200"));
        assertThat(over.items()).hasSize(1);
        assertThat(over.items().getFirst().allocated()).isEqualTo(gbp("400"));
        assertThat(over.items().getFirst().spent()).isEqualTo(gbp("600"));
        assertThat(over.items().getFirst().amount()).isEqualTo(gbp("200"));
    }

    @Test
    void underspending_adds_nothing_and_takes_nothing_off() {
        OverPlan over = EnvelopePlan.overPlan(inputs(row("Groceries", "200", "50", false)));

        assertThat(over.amount()).isEqualTo(gbp("0"));
        assertThat(over.items()).isEmpty();
    }

    @Test
    void spending_exactly_the_allocation_adds_nothing() {
        assertThat(EnvelopePlan.overPlan(inputs(row("Groceries", "200", "200", false))).amount())
                .isEqualTo(gbp("0"));
    }

    @Test
    void everything_spent_from_an_archived_envelope_counts() {
        OverPlan over = EnvelopePlan.overPlan(inputs(row("Holiday", "500", "120", true)));

        assertThat(over.amount()).isEqualTo(gbp("120"));
        assertThat(over.items().getFirst().archived()).isTrue();
    }

    @Test
    void an_archived_envelope_that_was_refunded_below_zero_never_raises_left() {
        assertThat(EnvelopePlan.overPlan(inputs(row("Holiday", "500", "-40", true))).amount())
                .isEqualTo(gbp("0"));
    }

    @Test
    void each_envelope_is_judged_on_its_own_so_one_cannot_cover_another() {
        OverPlan over =
                EnvelopePlan.overPlan(
                        inputs(
                                row("Groceries", "400", "600", false),
                                row("Fun", "300", "10", false)));

        assertThat(over.amount()).isEqualTo(gbp("200"));
    }

    @Test
    void the_categories_budgeted_are_the_live_envelopes_and_the_repeats_not_yet_copied() {
        UUID groceries = UUID.randomUUID();
        UUID archived = UUID.randomUUID();
        UUID repeating = UUID.randomUUID();
        EnvelopeInputs inputs =
                new EnvelopeInputs(
                        GBP,
                        AUGUST,
                        List.of(
                                new EnvelopeRow(
                                        UUID.randomUUID(),
                                        "Groceries",
                                        new BigDecimal("400"),
                                        false,
                                        groceries,
                                        BigDecimal.ZERO),
                                new EnvelopeRow(
                                        UUID.randomUUID(),
                                        "Old",
                                        new BigDecimal("400"),
                                        true,
                                        archived,
                                        BigDecimal.ZERO)),
                        List.of(
                                new SeriesRow(
                                        UUID.randomUUID(),
                                        "Fuel",
                                        new BigDecimal("80"),
                                        AUGUST,
                                        repeating)),
                        List.of(),
                        List.of());

        assertThat(EnvelopePlan.budgetedCategories(inputs))
                .containsExactlyInAnyOrder(groceries, repeating);
    }

    private static EnvelopeRow row(String name, String amount, String spent, boolean archived) {
        return new EnvelopeRow(
                UUID.randomUUID(),
                name,
                new BigDecimal(amount),
                archived,
                null,
                new BigDecimal(spent));
    }

    private static EnvelopeInputs inputs(EnvelopeRow... rows) {
        return new EnvelopeInputs(GBP, AUGUST, List.of(rows), List.of(), List.of(), List.of());
    }

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }
}
