package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The amortization schedule, interest saved and the origination check (docs/features/debt-plan.md,
 * The schedule, Interest saved, A mortgage's original terms).
 */
class DebtScheduleIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @Test
    void the_schedule_is_the_plans_rows_its_interest_is_the_plans_and_it_ends_at_zero()
            throws Exception {
        Household household = seedHousehold();
        UUID card = debt(household, "Card", "CREDIT_CARD", "4000.00", "21.000", "120.00", "");
        UUID loan = debt(household, "Loan", "PERSONAL_LOAN", "6000.00", "9.000", "150.00", "");
        extra(household, "200.00");

        JsonNode plan = JSON.readTree(household.owner().get("/api/debt-plan").body());
        for (JsonNode rung : plan.get("currencies").get(0).get("selected").get("rungs")) {
            UUID id = UUID.fromString(rung.get("debtId").asString());
            JsonNode schedule =
                    JSON.readTree(household.owner().get("/api/debts/" + id + "/schedule").body());

            assertThat(schedule.get("source").asString()).isEqualTo("PLAN");
            assertThat(schedule.get("totalInterest").asString())
                    .isEqualTo(rung.get("totalInterest").asString());
            assertThat(schedule.get("payoffMonth").asString())
                    .isEqualTo(rung.get("payoffMonth").asString());
            JsonNode lastYear = schedule.get("years").get(schedule.get("years").size() - 1);
            JsonNode lastMonth = lastYear.get("months").get(lastYear.get("months").size() - 1);
            assertThat(lastMonth.get("month").asString())
                    .isEqualTo(rung.get("payoffMonth").asString());
            assertThat(lastMonth.get("closingBalance").asString()).isEqualTo("0.0000");
            BigDecimal summed = BigDecimal.ZERO;
            for (JsonNode year : schedule.get("years")) {
                summed = summed.add(new BigDecimal(year.get("interest").asString()));
            }
            assertThat(summed).isEqualByComparingTo(rung.get("totalInterest").asString());
        }
        assertThat(card).isNotEqualTo(loan);
    }

    @Test
    void interest_saved_is_each_debt_at_its_own_minimum_less_the_plan_per_debt_and_in_total()
            throws Exception {
        Household household = seedHousehold();
        UUID card = debt(household, "Card", "CREDIT_CARD", "4000.00", "21.000", "120.00", "");
        debt(household, "Loan", "PERSONAL_LOAN", "6000.00", "9.000", "150.00", "");
        extra(household, "200.00");

        JsonNode group =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0);
        BigDecimal baselineSum = BigDecimal.ZERO;
        BigDecimal planSum = BigDecimal.ZERO;
        for (JsonNode rung : group.get("selected").get("rungs")) {
            JsonNode saved = rung.get("interestSaved");
            BigDecimal baseline = new BigDecimal(saved.get("baselineInterest").asString());
            BigDecimal planned = new BigDecimal(saved.get("planInterest").asString());
            assertThat(planned).isEqualByComparingTo(rung.get("totalInterest").asString());
            assertThat(new BigDecimal(saved.get("saved").asString()))
                    .isEqualByComparingTo(baseline.subtract(planned));
            assertThat(saved.get("monthsSooner").asInt()).isPositive();
            baselineSum = baselineSum.add(baseline);
            planSum = planSum.add(planned);
        }
        JsonNode total = group.get("interestSaved");
        assertThat(new BigDecimal(total.get("baselineInterest").asString()))
                .isEqualByComparingTo(baselineSum);
        assertThat(new BigDecimal(total.get("planInterest").asString()))
                .isEqualByComparingTo(group.get("selected").get("totalInterest").asString());
        assertThat(new BigDecimal(total.get("planInterest").asString()))
                .isEqualByComparingTo(planSum);
        assertThat(group.get("beforeAfter").get("planInterest")).isNotEmpty();
        // The before-and-after's last cumulative interest is the plan's total.
        JsonNode planInterest = group.get("beforeAfter").get("planInterest");
        assertThat(planInterest.get(planInterest.size() - 1).get("balance").asString())
                .isEqualTo(group.get("selected").get("totalInterest").asString());

        // The debt's own page says the same as its rung.
        JsonNode detail = JSON.readTree(household.owner().get("/api/debts/" + card).body());
        JsonNode rung = group.get("selected").get("rungs").get(0);
        assertThat(rung.get("debtId").asString()).isEqualTo(card.toString());
        assertThat(detail.get("interestSaved").toString())
                .isEqualTo(rung.get("interestSaved").toString());
        assertThat(detail.get("beforeAfter").get("baselineInterest")).isNotEmpty();
    }

    @Test
    void a_debt_whose_minimum_alone_never_clears_has_no_saving_and_says_why() throws Exception {
        Household household = seedHousehold();
        debt(household, "Card", "CREDIT_CARD", "6180.00", "22.900", "100.00", "");
        extra(household, "400.00");

        JsonNode group =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0);

        assertThat(group.get("interestSaved").get("reason").asString())
                .isEqualTo("baseline-never-clears");
        assertThat(group.get("interestSaved").get("saved").isNull()).isTrue();
        assertThat(group.get("beforeAfter").isNull()).isTrue();
    }

    @Test
    void a_viewer_reads_the_schedule_and_a_debt_id_that_is_not_the_households_is_404() {
        // Only an id this household does not have: a second household needs the singleton index
        // dropped (AccountCrossHouseholdIT), and the schedule is read through the same
        // household-scoped facts every other debt read uses.
        Household household = seedHousehold();
        UUID card = debt(household, "Card", "CREDIT_CARD", "4000.00", "21.000", "120.00", "");

        assertThat(household.viewer().get("/api/debts/" + card + "/schedule").status())
                .isEqualTo(200);
        assertThat(household.owner().get("/api/debts/" + UUID.randomUUID() + "/schedule").status())
                .isEqualTo(404);
    }

    @Test
    void the_origination_check_notes_a_minimum_that_disagrees_and_never_replaces_it() {
        Household household = seedHousehold();
        String terms = "\"originalBalance\":\"250000.00\",\"originalTermMonths\":360,";
        UUID high = debt(household, "Home", "MORTGAGE", "218454.93", "5.000", "1346.68", terms);
        UUID exact = debt(household, "Other", "MORTGAGE", "218454.93", "5.000", "1342.05", terms);

        ApiResponse disagrees = household.owner().get("/api/debts/" + high);
        ApiResponse agrees = household.owner().get("/api/debts/" + exact);

        // 250,000 × r ÷ (1 − (1 + r)^−360), r = 5 ÷ 1200: 1,342.05.
        assertThat(disagrees.stringField("formulaPayment")).isEqualTo("1342.0500");
        assertThat(disagrees.body()).contains("\"agrees\":false");
        assertThat(disagrees.stringField("minimumPayment")).isEqualTo("1346.6800");
        assertThat(agrees.body()).contains("\"agrees\":true");
        assertThat(household.owner().get("/api/debts/" + exact).numberField("originalTermMonths"))
                .isEqualTo(360);
        long version = household.owner().get("/api/debts/" + high).numberField("version");
        ApiResponse tooLong =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + high,
                                "{\"originalTermMonths\":601,\"version\":" + version + "}");
        assertThat(tooLong.status()).isEqualTo(400);
    }

    // ------------------------------------------------------------------------------- helpers

    private void extra(Household household, String amount) {
        long version = household.owner().get("/api/debt-plan").numberField("version");
        ApiResponse put =
                household
                        .owner()
                        .put(
                                "/api/debt-plan",
                                "{\"strategy\":\"AVALANCHE\",\"extraAmount\":\""
                                        + amount
                                        + "\",\"version\":"
                                        + version
                                        + "}");
        assertThat(put.status()).as(put.body()).isEqualTo(200);
    }

    private UUID debt(
            Household household,
            String name,
            String type,
            String balance,
            String apr,
            String minimum,
            String extraFields) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"%s","kind":"%s","type":"%s",%s"balance":"%s",
                                 "balanceDate":"%s","apr":"%s","minimumPayment":"%s"}
                                """
                                        .formatted(
                                                name,
                                                "CREDIT_CARD".equals(type)
                                                        ? "CREDIT_CARD"
                                                        : "INSTALLMENT",
                                                type,
                                                extraFields,
                                                balance,
                                                today(),
                                                apr,
                                                minimum));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }
}
