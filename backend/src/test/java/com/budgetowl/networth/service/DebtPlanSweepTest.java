package com.budgetowl.networth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.common.Money;
import com.budgetowl.networth.service.DebtPlanSweep.Inputs;
import com.budgetowl.networth.service.DebtPlanSweep.PlanDebt;
import com.budgetowl.networth.service.DebtPlanSweep.Start;
import com.budgetowl.networth.service.NetWorthSweep.AccountSeries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * What the plan's headline total is on a day, and where its history starts, with no database and no
 * Spring (docs/features/debt-plan.md, "Actual progress and the Today line").
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPlanSweepTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    private static Money money(Currency currency, String amount) {
        return Money.of(new BigDecimal(amount), currency);
    }

    private static PlanDebt debt(
            String name,
            Currency currency,
            String firstKnown,
            String settledOn,
            boolean held,
            Function<LocalDate, Money> balanceOn) {
        return new PlanDebt(
                UUID.randomUUID(),
                name,
                currency,
                null,
                firstKnown == null ? null : d(firstKnown),
                settledOn == null ? null : d(settledOn),
                held,
                balanceOn);
    }

    private static Function<LocalDate, Money> always(Currency currency, String amount) {
        return day -> money(currency, amount);
    }

    @Test
    void a_debt_a_card_took_over_counts_until_the_card_starts_and_the_card_after() {
        AccountSeries card =
                new AccountSeries(
                        UUID.randomUUID(),
                        "Store Card",
                        AccountType.CREDIT_CARD,
                        USD,
                        new BigDecimal("-4812.40"),
                        d("2026-03-01"),
                        true,
                        new java.util.TreeMap<>());
        PlanDebt handKept =
                new PlanDebt(
                        UUID.randomUUID(),
                        "Store Card",
                        USD,
                        null,
                        d("2026-01-01"),
                        null,
                        false,
                        always(USD, "4790.00"),
                        CountedDays.EVERY_DAY.takenOverBetween(d("2026-03-01"), null));
        PlanDebt followed =
                new PlanDebt(
                        UUID.randomUUID(),
                        "Store Card",
                        USD,
                        card,
                        d("2026-03-01"),
                        null,
                        true,
                        null);
        Inputs inputs = new Inputs(List.of(handKept, followed));

        assertThat(DebtPlanSweep.on(inputs, d("2026-02-28")).get(USD).amount())
                .as("before the card's ledger starts, the hand-kept figure")
                .isEqualByComparingTo("4790.00");
        assertThat(DebtPlanSweep.on(inputs, d("2026-03-01")).get(USD).amount())
                .as("from then, the card alone: never both")
                .isEqualByComparingTo("4812.40");
    }

    @Test
    void a_debt_put_back_after_its_follower_left_counts_again_from_that_day_and_never_beside_it() {
        AccountSeries card =
                new AccountSeries(
                        UUID.randomUUID(),
                        "Store Card",
                        AccountType.CREDIT_CARD,
                        USD,
                        new BigDecimal("-4812.40"),
                        d("2026-03-01"),
                        true,
                        new java.util.TreeMap<>());
        PlanDebt putBack =
                new PlanDebt(
                        UUID.randomUUID(),
                        "Store Card",
                        USD,
                        null,
                        d("2026-01-01"),
                        null,
                        true,
                        always(USD, "4790.00"),
                        CountedDays.EVERY_DAY.takenOverBetween(d("2026-03-01"), d("2026-07-10")));
        PlanDebt removed =
                new PlanDebt(
                        UUID.randomUUID(),
                        "Store Card",
                        USD,
                        card,
                        d("2026-03-01"),
                        null,
                        false,
                        null,
                        CountedDays.until(d("2026-07-10")));
        Inputs inputs = new Inputs(List.of(putBack, removed));

        assertThat(DebtPlanSweep.on(inputs, d("2026-02-28")).get(USD).amount())
                .isEqualByComparingTo("4790.00");
        assertThat(DebtPlanSweep.on(inputs, d("2026-07-09")).get(USD).amount())
                .as("while the card-backed debt was in the plan, the card alone")
                .isEqualByComparingTo("4812.40");
        assertThat(DebtPlanSweep.on(inputs, d("2026-07-10")).get(USD).amount())
                .as("from the day it left, the debt put back, as the plan counts it today")
                .isEqualByComparingTo("4790.00");
    }

    @Test
    void the_total_is_the_sum_of_what_each_known_debt_owed_that_day_in_its_currency() {
        Inputs inputs =
                new Inputs(
                        List.of(
                                debt("Visa", USD, "2026-01-01", null, true, always(USD, "100.00")),
                                debt("Car", USD, "2026-02-01", null, true, always(USD, "250.50")),
                                debt("Berlin", EUR, "2026-01-01", null, true, always(EUR, "40"))));

        Map<Currency, Money> january = DebtPlanSweep.on(inputs, d("2026-01-15"));
        Map<Currency, Money> february = DebtPlanSweep.on(inputs, d("2026-02-15"));

        assertThat(january.get(USD).amount()).isEqualByComparingTo("100.00");
        assertThat(february.get(USD).amount()).isEqualByComparingTo("350.50");
        assertThat(february.get(EUR).amount()).isEqualByComparingTo("40");
    }

    @Test
    void a_debt_paid_off_counts_until_the_day_and_zero_from_it() {
        Inputs inputs =
                new Inputs(
                        List.of(
                                debt(
                                        "Overdraft",
                                        USD,
                                        "2026-01-01",
                                        "2026-03-10",
                                        false,
                                        always(USD, "500.00"))));

        assertThat(DebtPlanSweep.on(inputs, d("2026-03-09")).get(USD).amount())
                .isEqualByComparingTo("500.00");
        assertThat(DebtPlanSweep.on(inputs, d("2026-03-10")).get(USD).amount())
                .isEqualByComparingTo("0");
        assertThat(DebtPlanSweep.on(inputs, d("2026-04-01")).get(USD).amount())
                .as("still a row, so the line goes down to zero rather than stopping")
                .isEqualByComparingTo("0");
    }

    @Test
    void a_debt_at_or_below_zero_is_not_ranked_and_counts_nothing() {
        Inputs inputs =
                new Inputs(
                        List.of(
                                debt("Visa", USD, "2026-01-01", null, true, always(USD, "100.00")),
                                debt(
                                        "Overpaid",
                                        USD,
                                        "2026-01-01",
                                        null,
                                        true,
                                        always(USD, "-30.00"))));

        assertThat(DebtPlanSweep.on(inputs, d("2026-02-01")).get(USD).amount())
                .isEqualByComparingTo("100.00");
    }

    @Test
    void nothing_is_known_before_a_debts_first_day_and_no_row_is_made_for_it() {
        Inputs inputs =
                new Inputs(
                        List.of(
                                debt(
                                        "Visa",
                                        USD,
                                        "2026-02-01",
                                        null,
                                        true,
                                        always(USD, "100.00"))));

        assertThat(DebtPlanSweep.on(inputs, d("2026-01-31"))).isEmpty();
    }

    @Test
    void a_debt_read_from_a_card_is_the_cards_balance_the_other_way_up() {
        TreeMap<LocalDate, BigDecimal> running = new TreeMap<>();
        running.put(d("2026-02-01"), new BigDecimal("-120.00"));
        AccountSeries card =
                new AccountSeries(
                        UUID.randomUUID(),
                        "Travel",
                        AccountType.CREDIT_CARD,
                        USD,
                        new BigDecimal("-300.00"),
                        d("2026-01-01"),
                        true,
                        running);
        PlanDebt cardDebt =
                new PlanDebt(
                        UUID.randomUUID(), "Travel", USD, card, d("2026-01-01"), null, true, null);

        Inputs inputs = new Inputs(List.of(cardDebt));

        assertThat(DebtPlanSweep.on(inputs, d("2026-01-15")).get(USD).amount())
                .isEqualByComparingTo("300.00");
        assertThat(DebtPlanSweep.on(inputs, d("2026-02-02")).get(USD).amount())
                .isEqualByComparingTo("420.00");
    }

    @Test
    void history_starts_at_the_later_of_the_plan_and_the_latest_held_debt() {
        PlanDebt old = debt("Visa", USD, "2026-01-01", null, true, always(USD, "1"));
        PlanDebt recent = debt("Dental", USD, "2026-07-20", null, true, always(USD, "1"));

        Start planLater = DebtPlanSweep.start(new Inputs(List.of(old, recent)), d("2026-08-01"));
        Start debtLater = DebtPlanSweep.start(new Inputs(List.of(old, recent)), d("2026-05-01"));

        assertThat(planLater.day()).isEqualTo(d("2026-08-01"));
        assertThat(planLater.debtId()).as("the plan sets it").isNull();
        assertThat(debtLater.day()).isEqualTo(d("2026-07-20"));
        assertThat(debtLater.debtId()).isEqualTo(recent.id());
        assertThat(debtLater.name()).isEqualTo("Dental");
    }

    @Test
    void a_tie_is_named_for_the_plan() {
        PlanDebt debt = debt("Visa", USD, "2026-05-01", null, true, always(USD, "1"));

        Start start = DebtPlanSweep.start(new Inputs(List.of(debt)), d("2026-05-01"));

        assertThat(start.day()).isEqualTo(d("2026-05-01"));
        assertThat(start.debtId()).isNull();
    }

    @Test
    void a_debt_paid_off_or_not_held_never_moves_the_start() {
        PlanDebt paid = debt("Overdraft", USD, "2026-08-10", "2026-08-18", false, always(USD, "1"));

        Start start = DebtPlanSweep.start(new Inputs(List.of(paid)), d("2026-05-01"));

        assertThat(start.day()).isEqualTo(d("2026-05-01"));
    }

    @Test
    void there_is_no_history_without_a_plan() {
        PlanDebt debt = debt("Visa", USD, "2026-05-01", null, true, always(USD, "1"));

        assertThat(DebtPlanSweep.start(new Inputs(List.of(debt)), null).day()).isNull();
    }

    @Test
    void a_held_debt_with_no_known_day_leaves_no_history() {
        PlanDebt unknown = debt("Mystery", USD, null, null, true, always(USD, "1"));

        assertThat(DebtPlanSweep.start(new Inputs(List.of(unknown)), d("2026-05-01")).day())
                .isNull();
    }

    @Test
    void history_never_starts_before_1900() {
        PlanDebt debt = debt("Old", USD, "1850-01-01", null, true, always(USD, "1"));

        assertThat(DebtPlanSweep.start(new Inputs(List.of(debt)), d("1800-01-01")).day())
                .isEqualTo(d("1900-01-01"));
    }
}
