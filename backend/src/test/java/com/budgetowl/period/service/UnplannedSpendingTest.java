package com.budgetowl.period.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.period.persistence.SpendingGroup;
import com.budgetowl.period.persistence.SpendingItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The rule on its own (ADR-0064, #111): ownership counts and a category is only a label. The
 * filters the query applies (transfer, currency, ownership) are proved in the integration tests.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UnplannedSpendingTest {

    private static final Currency GBP = Currency.getInstance("GBP");
    private static final LocalDate DAY = LocalDate.of(2026, 8, 19);
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);

    private final UnplannedSpending rule = new UnplannedSpending(GBP);

    @Test
    void an_outflow_counts_whatever_its_category() {
        UUID anything = UUID.randomUUID();

        assertThat(total(group(anything, "-150.00", "0"))).isEqualTo(gbp("150.00"));
        assertThat(total(group(null, "-94.10", "0"))).isEqualTo(gbp("94.10"));
    }

    @Test
    void an_inflow_never_nets() {
        UUID anything = UUID.randomUUID();

        assertThat(total(group(anything, "-50.00", "20.00"))).isEqualTo(gbp("50.00"));
        assertThat(total(group(anything, "0", "2620.00"))).isEqualTo(gbp("0"));
    }

    @Test
    void the_range_bounds_are_inclusive_and_an_empty_range_is_zero() {
        List<SpendingGroup> groups =
                List.of(
                        new SpendingGroup(DAY, null, new BigDecimal("-1.00"), BigDecimal.ZERO),
                        new SpendingGroup(
                                DAY.plusDays(1), null, new BigDecimal("-2.00"), BigDecimal.ZERO));

        assertThat(rule.between(groups, DAY, DAY)).isEqualTo(gbp("1.00"));
        assertThat(rule.between(groups, DAY, DAY.plusDays(1))).isEqualTo(gbp("3.00"));
        assertThat(rule.between(groups, DAY.plusDays(1), DAY)).isEqualTo(gbp("0"));
    }

    @Test
    void an_answer_attaching_a_row_takes_it_out() {
        Money adjusted =
                rule.adjusted(gbp("18.50"), DAY, DAY, DAY, new BigDecimal("-18.50"), true, true);

        assertThat(adjusted).isEqualTo(gbp("0"));
    }

    @Test
    void an_answer_that_attaches_nothing_changes_nothing() {
        Money adjusted =
                rule.adjusted(gbp("18.50"), DAY, DAY, DAY, new BigDecimal("-18.50"), false, true);

        assertThat(adjusted).isEqualTo(gbp("18.50"));
    }

    @Test
    void a_row_the_groups_did_not_count_is_not_adjusted() {
        Money adjusted =
                rule.adjusted(gbp("10.00"), DAY, DAY, DAY, new BigDecimal("-18.50"), true, false);

        assertThat(adjusted).isEqualTo(gbp("10.00"));
    }

    @Test
    void a_row_outside_the_range_is_not_adjusted() {
        Money adjusted =
                rule.adjusted(
                        gbp("10.00"),
                        DAY,
                        DAY,
                        DAY.plusDays(1),
                        new BigDecimal("-18.50"),
                        true,
                        true);

        assertThat(adjusted).isEqualTo(gbp("10.00"));
    }

    @Test
    void the_month_adds_up_outflows_only_and_reports_no_refunds_or_covered_categories() {
        NotInPlan month =
                rule.notInPlan(
                        AUGUST,
                        List.of(
                                group(UUID.randomUUID(), "-80.00", "30.00"),
                                group(null, "-20.00", "0")),
                        List.of(),
                        BigDecimal.ZERO);

        assertThat(month.amount()).isEqualTo(gbp("100.00"));
        assertThat(month.refunds()).isEqualTo(gbp("0"));
        assertThat(month.itemCount()).isEqualTo(2);
        assertThat(month.notCounted()).isEmpty();
    }

    @Test
    void money_taken_out_of_a_goal_pays_for_spending_and_never_goes_below_zero() {
        List<SpendingGroup> groups = List.of(group(null, "-80.00", "0"));

        assertThat(rule.notInPlan(AUGUST, groups, List.of(), new BigDecimal("30.00")).amount())
                .isEqualTo(gbp("50.00"));
        NotInPlan overshoot = rule.notInPlan(AUGUST, groups, List.of(), new BigDecimal("500.00"));
        assertThat(overshoot.amount()).isEqualTo(gbp("0"));
        assertThat(overshoot.goalWithdrawals()).isEqualTo(gbp("500.00"));
    }

    @Test
    void only_the_months_own_days_count_and_items_beyond_fifty_are_counted_not_listed() {
        List<SpendingItem> items = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            items.add(new SpendingItem(UUID.randomUUID(), DAY, "p", "a", new BigDecimal("-1.00")));
        }
        NotInPlan month =
                rule.notInPlan(
                        AUGUST,
                        List.of(
                                new SpendingGroup(
                                        DAY, null, new BigDecimal("-60.00"), BigDecimal.ZERO, 60),
                                new SpendingGroup(
                                        LocalDate.of(2026, 9, 1),
                                        null,
                                        new BigDecimal("-99.00"),
                                        BigDecimal.ZERO)),
                        items,
                        BigDecimal.ZERO);

        assertThat(month.amount()).isEqualTo(gbp("60.00"));
        assertThat(month.items()).hasSize(50);
        assertThat(month.itemCount()).isEqualTo(60);
        assertThat(month.truncated()).isTrue();
        assertThat(month.items().getFirst().amount()).isEqualTo(gbp("1.00"));
    }

    private Money total(SpendingGroup group) {
        return rule.between(List.of(group), DAY, DAY);
    }

    private static SpendingGroup group(UUID category, String outflow, String inflow) {
        return new SpendingGroup(DAY, category, new BigDecimal(outflow), new BigDecimal(inflow));
    }

    private static Money gbp(String amount) {
        return Money.of(amount, "GBP");
    }
}
