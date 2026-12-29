package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The roll-over in words, both dates on a debt's page, and a debt that takes no roll-over
 * (docs/features/debt-plan.md, Rolling over, and a debt that takes none).
 */
class DebtRollOverIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private static String period() {
        return YearMonth.from(LocalDate.parse(today())).toString();
    }

    @Test
    void a_debt_in_the_plan_shows_its_own_date_its_plan_date_and_when_the_roll_over_starts()
            throws Exception {
        Household household = seedHousehold();
        UUID card = debt(household, "Card", "CREDIT_CARD", "3000.00", "24.000", "90.00", "");
        UUID mortgage =
                debt(household, "Mortgage", "MORTGAGE", "218454.93", "5.625", "1346.68", "");
        extra(household, "500.00");

        JsonNode rungs =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0)
                        .get("selected")
                        .get("rungs");
        String cardClears = rungs.get(0).get("payoffMonth").asString();
        assertThat(rungs.get(0).get("rollOver").isNull()).isTrue();
        JsonNode rollOver = rungs.get(1).get("rollOver");
        assertThat(rollOver.get("fromMonth").asString()).isEqualTo(cardClears);
        assertThat(rollOver.get("afterName").asString()).isEqualTo("Card");
        assertThat(rollOver.get("amount").asString()).isEqualTo("1936.6800");
        assertThat(rollOver.get("rolledIn").asString()).isEqualTo("590.0000");

        JsonNode detail = JSON.readTree(household.owner().get("/api/debts/" + mortgage).body());
        JsonNode debt = detail.get("debt");
        YearMonth own = YearMonth.parse(debt.get("payoffMonth").asString());
        YearMonth inPlan = YearMonth.parse(debt.get("planPayoffMonth").asString());
        assertThat(inPlan).isBefore(own);
        assertThat(inPlan.toString()).isEqualTo(rungs.get(1).get("payoffMonth").asString());
        assertThat(debt.get("rollOver").get("fromMonth").asString()).isEqualTo(cardClears);
        assertThat(card).isNotEqualTo(mortgage);
    }

    @Test
    void freed_money_and_the_extra_skip_a_debt_that_takes_none_and_return_when_none_is_left()
            throws Exception {
        Household household = seedHousehold();
        UUID card = debt(household, "Card", "CREDIT_CARD", "3000.00", "24.000", "90.00", "");
        UUID mortgage =
                debt(
                        household,
                        "Mortgage",
                        "MORTGAGE",
                        "218454.93",
                        "5.625",
                        "1346.68",
                        "\"noRollOver\":true,");
        extra(household, "500.00");

        JsonNode selected =
                JSON.readTree(household.owner().get("/api/debt-plan").body())
                        .get("currencies")
                        .get(0)
                        .get("selected");
        JsonNode mortgageRung = selected.get("rungs").get(1);
        assertThat(mortgageRung.get("noRollOver").asBoolean()).isTrue();
        assertThat(mortgageRung.get("rollOver").isNull()).isTrue();
        assertThat(selected.get("returned").get("fromMonth").asString())
                .isEqualTo(selected.get("rungs").get(0).get("payoffMonth").asString());
        assertThat(selected.get("returned").get("amount").asString()).isEqualTo("590.0000");
        assertThat(
                        household
                                .owner()
                                .get("/api/periods/" + period() + "/summary")
                                .stringField("debtPlanExtra"))
                .as("the card still takes it this month")
                .isEqualTo("500.0000");

        // Paid off, the card leaves only a debt that takes nothing: the extra is back in What's
        // left, and the summary stops counting it.
        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/debts/" + card + "/payments",
                                "{\"paidDate\":\"" + today() + "\",\"amount\":\"3100.00\"}");
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(household.owner().get("/api/periods/" + period() + "/summary").body())
                .contains("\"debtPlanExtra\":null");

        // Off again by default for an older client's PATCH, which does not mention it.
        long version = household.owner().get("/api/debts/" + mortgage).numberField("version");
        household
                .owner()
                .patch("/api/debts/" + mortgage, "{\"name\":\"Home\",\"version\":" + version + "}");
        assertThat(household.owner().get("/api/debts/" + mortgage).body())
                .contains("\"noRollOver\":true");
    }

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
