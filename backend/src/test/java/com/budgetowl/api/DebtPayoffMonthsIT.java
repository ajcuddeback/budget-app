package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Future months leave out a debt once the payoff plan clears it (#84, ADR-0081): the month after
 * the plan's payoff month, What's left, the summary and the planner all stop counting it and its
 * bill, and what it paid rolls on to the next debt exactly as {@code /debt-plan} rolls it. The
 * planner's 12-month run (#86) is those months one after another.
 *
 * <p>Two debts at 0%, so every month is checked by hand. A $600 phone loan paid by its $100 bill,
 * and a $4,000 card at a $200 minimum, snowball, $100 extra: $400 a month. The loan takes $200 a
 * month and clears in month 3 (now + 2). The card takes $200 for three months, then $400, and
 * clears in month 12 (now + 11).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPayoffMonthsIT extends PlannerTestBase {

    private static String loanPayoff() {
        return now().plusMonths(2).toString();
    }

    private static String cardPayoff() {
        return now().plusMonths(11).toString();
    }

    private record Debts(UUID bill, UUID loan, UUID card) {}

    @Test
    void the_month_after_the_plan_clears_a_debt_it_and_its_bill_are_gone_and_its_money_rolls_on() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Debts debts = seed(owner, "100.00");

        assertThat(payoff(owner, "", debts.loan())).isEqualTo(loanPayoff());
        assertThat(payoff(owner, "", debts.card())).isEqualTo(cardPayoff());

        // The payoff month still counts the loan through its bill.
        JsonNode paidOffMonth = summary(owner, now().plusMonths(2));
        assertThat(paidOffMonth.get("debtPayments").asString()).isEqualTo("400.0000");
        assertThat(paidOffMonth.get("billsExcludingDebts").asString()).isEqualTo("0.0000");
        assertThat(paidOffMonth.get("debtPlanExtra").asString()).isEqualTo("100.0000");

        // The month after: no loan, no bill, and its $100 rolls on to the card in the plan's part.
        JsonNode after = summary(owner, now().plusMonths(3));
        assertThat(after.get("debtPayments").asString()).isEqualTo("400.0000");
        assertThat(after.get("debtPlanExtra").asString()).isEqualTo("200.0000");
        assertThat(after.get("bills").asString()).isEqualTo("0.0000");
        assertThat(after.get("left").asString()).isEqualTo(paidOffMonth.get("left").asString());
        JsonNode debtLine = after.get("breakdown").get("debtPayments");
        assertThat(ids(debtLine.get("items"))).containsExactly(debts.card().toString());
        assertThat(reason(debtLine, debts.loan())).isEqualTo("PAID_OFF_BY_PLAN");
        assertThat(reason(after.get("breakdown").get("bills"), debts.bill()))
                .isEqualTo("PAID_OFF_BY_PLAN");

        // The card's payoff month still pays it; the month after, the plan has nothing left to pay.
        assertThat(summary(owner, now().plusMonths(11)).get("debtPayments").asString())
                .isEqualTo("400.0000");
        JsonNode debtFree = summary(owner, now().plusMonths(12));
        assertThat(debtFree.get("debtPayments").asString()).isEqualTo("0.0000");
        assertThat(debtFree.get("debtPlanExtra").isNull()).isTrue();
        assertThat(money(debtFree, "left").subtract(money(paidOffMonth, "left")))
                .isEqualByComparingTo("400");
    }

    @Test
    void this_month_and_the_payoff_month_count_every_debt_as_before() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Debts debts = seed(owner, "100.00");

        for (int ahead = 0; ahead <= 2; ahead++) {
            JsonNode month = summary(owner, now().plusMonths(ahead));
            assertThat(ids(month.get("breakdown").get("debtPayments").get("items")))
                    .as("month %d", ahead)
                    .containsExactlyInAnyOrder(debts.loan().toString(), debts.card().toString());
            assertThat(month.get("debtPayments").asString()).isEqualTo("400.0000");
        }
    }

    @Test
    void
            the_planner_drops_each_debt_by_its_own_sides_plan_and_agrees_with_the_debt_plans_what_if() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Debts debts = seed(owner, "100.00");
        UUID scenario = scenario(owner, "Pay faster");
        change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"300.00\"}");

        // $600 a month: the loan clears in month 2 and the card in month 8, by /debt-plan's
        // what-if.
        String loanFaster = payoff(owner, "?extraAmount=300.00", debts.loan());
        String cardFaster = payoff(owner, "?extraAmount=300.00", debts.card());
        assertThat(loanFaster).isEqualTo(now().plusMonths(1).toString());
        assertThat(cardFaster).isEqualTo(now().plusMonths(7).toString());

        // Each month's real column is the real summary; the scenario drops the loan a month sooner.
        for (int ahead = 0; ahead <= 13; ahead++) {
            JsonNode compared = comparison(owner, scenario, now().plusMonths(ahead));
            JsonNode real = summary(owner, now().plusMonths(ahead));
            for (String figure : FIGURES) {
                assertThat(compared.get("real").get(figure).asString())
                        .as("%s in month %d", figure, ahead)
                        .isEqualTo(real.get(figure).asString());
            }
        }
        JsonNode month2 = comparison(owner, scenario, now().plusMonths(1));
        assertThat(billLine(month2, debts.bill()).get("scenario").asString()).isEqualTo("100.0000");
        assertThat(month2.get("note").isNull()).isTrue();

        JsonNode month3 = comparison(owner, scenario, now().plusMonths(2));
        assertThat(billLine(month3, debts.bill()).get("real").asString()).isEqualTo("100.0000");
        assertThat(billLine(month3, debts.bill()).get("scenario").asString()).isEqualTo("0.0000");
        assertThat(month3.get("scenario").get("debtPayments").asString()).isEqualTo("600.0000");
        assertThat(month3.get("real").get("debtPayments").asString()).isEqualTo("400.0000");
        assertThat(month3.get("note").get("code").asString()).isEqualTo("paid-off-debts-left-out");

        // The scenario is debt-free after month 8; the real plan still pays until month 12.
        assertThat(
                        comparison(owner, scenario, now().plusMonths(7))
                                .get("scenario")
                                .get("debtPayments")
                                .asString())
                .isEqualTo("600.0000");
        JsonNode month9 = comparison(owner, scenario, now().plusMonths(8));
        assertThat(month9.get("scenario").get("debtPayments").asString()).isEqualTo("0.0000");
        assertThat(month9.get("real").get("debtPayments").asString()).isEqualTo("400.0000");
        assertThat(month9.get("difference").get("left").asString()).isEqualTo("400.0000");
    }

    @Test
    void the_twelve_month_run_is_each_months_comparison_and_names_both_debt_free_months() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        seed(owner, "100.00");
        bill(owner, "Gym", "40.00", MONTHLY_1);
        UUID scenario = scenario(owner, "Pay faster");
        change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"300.00\"}");

        JsonNode run = ok(owner.get("/api/scenarios/" + scenario + "/months"));

        assertThat(run.get("currency").asString()).isEqualTo("GBP");
        assertThat(run.get("months")).hasSize(12);
        for (int i = 0; i < 12; i++) {
            JsonNode month = run.get("months").get(i);
            JsonNode compared = comparison(owner, scenario, now().plusMonths(i + 1));
            assertThat(month.get("month").asString()).isEqualTo(now().plusMonths(i + 1).toString());
            for (String side : new String[] {"real", "scenario", "difference"}) {
                for (String figure : FIGURES) {
                    assertThat(month.get(side).get(figure).asString())
                            .as("%s %s in month %d", side, figure, i + 1)
                            .isEqualTo(compared.get(side).get(figure).asString());
                }
            }
        }
        assertThat(run.get("realDebtFree").asString()).isEqualTo(cardPayoff());
        assertThat(run.get("scenarioDebtFree").asString())
                .isEqualTo(now().plusMonths(7).toString())
                .isEqualTo(
                        ok(owner.get("/api/debt-plan/projection?extraAmount=300.00"))
                                .get("currencies")
                                .get(0)
                                .get("selected")
                                .get("debtFreeMonth")
                                .asString());
        assertThat(run.get("months").get(8).get("difference").get("left").asString())
                .isEqualTo("400.0000");
    }

    @Test
    void a_run_with_no_debt_names_no_debt_free_month() {
        ApiClient owner = seedHousehold().owner();
        bill(owner, "Rent", "1450.00", MONTHLY_1);
        UUID scenario = scenario(owner, "As it is");

        JsonNode run = ok(owner.get("/api/scenarios/" + scenario + "/months"));

        assertThat(run.get("months")).hasSize(12);
        assertThat(run.get("realDebtFree").isNull()).isTrue();
        assertThat(run.get("scenarioDebtFree").isNull()).isTrue();
        for (JsonNode month : run.get("months")) {
            assertThat(month.get("difference").get("left").asString()).isEqualTo("0.0000");
        }
    }

    @Test
    void a_planned_extra_that_clears_a_debt_sooner_moves_the_month_it_leaves_whats_left() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Debts debts = seed(owner, "100.00");
        ApiResponse planned =
                owner.post(
                        "/api/debt-plan/planned-extras",
                        "{\"debtId\":\"%s\",\"month\":\"%s\",\"amount\":\"200.00\"}"
                                .formatted(debts.loan(), now().plusMonths(1)));
        assertThat(planned.status()).as(planned.body()).isEqualTo(201);

        // $200 + $200 planned in month 2 clears the loan's last $400 there.
        assertThat(payoff(owner, "", debts.loan())).isEqualTo(now().plusMonths(1).toString());
        JsonNode payoffMonth = summary(owner, now().plusMonths(1));
        assertThat(ids(payoffMonth.get("breakdown").get("debtPayments").get("items")))
                .contains(debts.loan().toString());
        JsonNode after = summary(owner, now().plusMonths(2));
        assertThat(ids(after.get("breakdown").get("debtPayments").get("items")))
                .containsExactly(debts.card().toString());
        assertThat(after.get("debtPlanExtra").asString()).isEqualTo("200.0000");
    }

    @Test
    void with_no_plan_row_the_minimums_still_roll_on_as_the_debt_plan_projects_them() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Debts debts = seed(owner, null);

        // $300 a month of minimums: the loan clears in month 6, then the card takes all $300.
        String loanPayoff = payoff(owner, "", debts.loan());
        assertThat(loanPayoff).isEqualTo(now().plusMonths(5).toString());
        JsonNode after = summary(owner, now().plusMonths(6));
        assertThat(after.get("debtPayments").asString()).isEqualTo("300.0000");
        assertThat(after.get("debtPlanExtra").asString()).isEqualTo("100.0000");
        assertThat(after.get("left").asString())
                .isEqualTo(summary(owner, now().plusMonths(5)).get("left").asString());
    }

    @Test
    void a_bill_that_ends_stops_in_the_month_after_on_both_sides_of_the_planner() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        seed(owner, "100.00");
        ApiResponse gym =
                owner.post(
                        "/api/bills",
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":%s,\"endDate\":\"%s\"}"
                                .formatted(MONTHLY_1, now().plusMonths(1).atEndOfMonth()));
        UUID gymId = created(gym, "the gym");
        UUID scenario = scenario(owner, "As it is");

        JsonNode last = comparison(owner, scenario, now().plusMonths(1));
        assertThat(billLine(last, gymId).get("real").asString()).isEqualTo("40.0000");
        assertThat(billLine(last, gymId).get("scenario").asString()).isEqualTo("40.0000");
        JsonNode ended = comparison(owner, scenario, now().plusMonths(2));
        assertThat(billLine(ended, gymId).get("real").asString()).isEqualTo("0.0000");
        assertThat(billLine(ended, gymId).get("scenario").asString()).isEqualTo("0.0000");
    }

    // ------------------------------------------------------------------------------- helpers

    /** The two debts, and a plan row with {@code extra}, or none when it is null. */
    private Debts seed(ApiClient owner, String extra) {
        created(
                owner.post(
                        "/api/income",
                        "{\"name\":\"Salary\",\"amount\":\"3000.00\",\"schedule\":"
                                + MONTHLY_1
                                + "}"),
                "income");
        UUID bill = bill(owner, "Phone loan payment", "100.00", MONTHLY_15);
        UUID loan = createDebt(owner, "Phone loan", "600.00", "0.000", "100.00", bill);
        UUID card = createDebt(owner, "Card", "4000.00", "0.000", "200.00", null);
        if (extra != null) {
            long version = ok(owner.get("/api/debt-plan")).get("version").asLong();
            ApiResponse plan =
                    owner.put(
                            "/api/debt-plan",
                            "{\"strategy\":\"SNOWBALL\",\"extraAmount\":\"%s\",\"version\":%d}"
                                    .formatted(extra, version));
            assertThat(plan.status()).as(plan.body()).isEqualTo(200);
        }
        return new Debts(bill, loan, card);
    }

    /** A rung's payoff month in {@code /debt-plan}, or its what-if with {@code query}. */
    private static String payoff(ApiClient owner, String query, UUID debt) {
        String path = query.isEmpty() ? "/api/debt-plan" : "/api/debt-plan/projection" + query;
        JsonNode rungs = ok(owner.get(path)).get("currencies").get(0).get("selected").get("rungs");
        for (JsonNode rung : rungs) {
            if (debt.toString().equals(rung.get("debtId").asString())) {
                return rung.get("payoffMonth").asString();
            }
        }
        throw new AssertionError("no rung for " + debt);
    }

    private static List<String> ids(JsonNode items) {
        List<String> ids = new ArrayList<>();
        for (JsonNode item : items) {
            ids.add(item.get("id").asString());
        }
        return ids;
    }

    private static String reason(JsonNode term, UUID id) {
        for (JsonNode item : term.get("notCounted")) {
            if (id.toString().equals(item.get("id").asString())) {
                return item.get("reason").asString();
            }
        }
        throw new AssertionError("not listed as not counted: " + id + " in " + term);
    }

    private static JsonNode billLine(JsonNode comparison, UUID bill) {
        for (JsonNode line : comparison.get("bills")) {
            if (bill.toString().equals(line.get("id").asString())) {
                return line;
            }
        }
        throw new AssertionError("no line for " + bill + " in " + comparison.get("bills"));
    }

    private static BigDecimal money(JsonNode node, String field) {
        return new BigDecimal(node.get(field).asString());
    }
}
