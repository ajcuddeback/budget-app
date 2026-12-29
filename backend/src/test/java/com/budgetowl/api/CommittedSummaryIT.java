package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Committed this month" (ADR-0049): the same subtraction as {@code left}, regrouped into bills,
 * envelopes, debt payments and goals, each with what it adds up and what it leaves out.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CommittedSummaryIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static YearMonth now() {
        return YearMonth.now(ZoneOffset.UTC);
    }

    /** A month ahead, before the payoff plan clears either debt (ADR-0081). */
    private static String month() {
        return now().plusMonths(2).toString();
    }

    @Test
    void committed_is_its_four_parts_and_left_is_income_less_it() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        income(owner, "2400.00");
        bill(owner, "Rent", "900.00", "{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}");
        UUID carPayment = bill(owner, "Car payment", "342.00", MONTHLY_15);
        UUID carLoan = createDebt(owner, "Car loan", "10650.00", "6.400", "342.00", carPayment);
        createDebt(owner, "Visa", "6180.00", "22.900", "185.00", null);
        envelope(owner, "Groceries", month(), "400.00");
        goal(
                owner,
                "{\"name\":\"Japan\",\"targetAmount\":\"3500\",\"monthlyContribution\":\"110\"}");

        JsonNode summary = summary(owner, month());

        // The existing fields keep their meaning: 2400 − 1242 − 400 − 185 − 110.
        assertThat(summary.get("bills").asString()).isEqualTo("1242.0000");
        assertThat(summary.get("debtMinimumsNotInBills").asString()).isEqualTo("185.0000");
        assertThat(summary.get("left").asString()).isEqualTo("463.0000");
        // The car payment moves from Bills to Debt payments; nothing else moves.
        assertThat(summary.get("billsExcludingDebts").asString()).isEqualTo("900.0000");
        assertThat(summary.get("debtPayments").asString()).isEqualTo("527.0000");
        assertThat(summary.get("committed").asString()).isEqualTo("1937.0000");

        JsonNode parts = summary.get("breakdown");
        assertThat(names(parts.get("bills").get("items"))).containsExactly("Rent");
        JsonNode payments = parts.get("debtPayments").get("items");
        assertThat(names(payments)).containsExactly("Car loan", "Visa");
        assertThat(payments.get(0).get("id").asString()).isEqualTo(carLoan.toString());
        assertThat(payments.get(0).get("billName").asString()).isEqualTo("Car payment");
        assertThat(payments.get(0).get("amount").asString()).isEqualTo("342.0000");
        assertThat(payments.get(1).get("billId").isNull()).isTrue();
        assertThat(names(parts.get("envelopes").get("items"))).containsExactly("Groceries");
        assertThat(parts.get("goals").get("amount").asString()).isEqualTo("110.0000");
    }

    /** The owner's goal read $0 on 0.4.0: a goal with a monthly amount counts this month. */
    @Test
    void a_goal_with_a_monthly_amount_counts_this_month() {
        Household household = seedHousehold();
        income(household.owner(), "2400.00");
        goal(
                household.owner(),
                "{\"name\":\"Emergency fund\",\"targetAmount\":\"6000\",\"monthlyContribution\":\"250\"}");

        JsonNode summary = summary(household.owner(), now().toString());

        assertThat(summary.get("goalsSetAside").asString()).isEqualTo("250.0000");
        assertThat(summary.get("committed").asString()).isEqualTo("250.0000");
        assertThat(summary.get("left").asString()).isEqualTo("2150.0000");
        JsonNode goals = summary.get("breakdown").get("goals");
        assertThat(names(goals.get("items"))).containsExactly("Emergency fund");
        assertThat(goals.get("notCounted")).isEmpty();
    }

    @Test
    void a_zero_goals_line_names_each_goal_and_why_it_counts_nothing() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID archived =
                goal(
                        owner,
                        "{\"name\":\"Old car\",\"targetAmount\":\"900\",\"monthlyContribution\":\"50\"}");
        owner.post("/api/goals/" + archived + "/archive", null);
        goal(
                owner,
                "{\"name\":\"Lisbon\",\"targetAmount\":\"2000\",\"currency\":\"EUR\","
                        + "\"monthlyContribution\":\"150\"}");
        UUID later = goal(owner, "{\"name\":\"Sofa\",\"targetAmount\":\"1200\"}");
        long version = owner.get("/api/goals/" + later).numberField("version");
        owner.put(
                "/api/goals/" + later + "/contribution-plan/" + now().plusMonths(1),
                "{\"monthlyAmount\":\"100\",\"version\":%d}".formatted(version));

        JsonNode goals = summary(owner, now().toString()).get("breakdown").get("goals");

        assertThat(goals.get("amount").asString()).isEqualTo("0.0000");
        assertThat(goals.get("items")).isEmpty();
        assertThat(reasons(goals.get("notCounted")))
                .containsExactlyInAnyOrder(
                        "Old car ARCHIVED", "Lisbon OTHER_CURRENCY", "Sofa NOTHING_THIS_MONTH");
    }

    @Test
    void the_other_lines_say_why_they_count_nothing() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        bill(
                owner,
                "Insurance",
                "480.00",
                "{\"kind\":\"YEARLY\",\"dayOfMonth\":15,\"month\":%d}"
                        .formatted(now().plusMonths(5).getMonthValue()));
        UUID gym = bill(owner, "Gym", "30.00", MONTHLY_15);
        long version = owner.get("/api/bills/" + gym + "?period=" + month()).numberField("version");
        assertThat(
                        owner.patch(
                                        "/api/bills/" + gym,
                                        "{\"active\":false,\"version\":%d}".formatted(version))
                                .status())
                .isEqualTo(200);
        envelope(owner, "Groceries", now().plusMonths(1).toString(), "400.00");
        UUID oldCard = createDebt(owner, "Old card", "500.00", "19.900", "25.00", null);
        owner.post("/api/debts/" + oldCard + "/archive", null);

        JsonNode parts = summary(owner, month()).get("breakdown");

        assertThat(reasons(parts.get("bills").get("notCounted")))
                .containsExactlyInAnyOrder("Insurance NOTHING_THIS_MONTH", "Gym ARCHIVED");
        assertThat(reasons(parts.get("envelopes").get("notCounted")))
                .containsExactly("Groceries NOTHING_THIS_MONTH");
        assertThat(reasons(parts.get("debtPayments").get("notCounted")))
                .containsExactly("Old card ARCHIVED");
    }

    @Test
    void a_viewer_reads_the_breakdown() {
        Household household = seedHousehold();
        createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);

        JsonNode summary = summary(household.viewer(), month());

        assertThat(summary.get("debtPayments").asString()).isEqualTo("185.0000");
    }

    // ------------------------------------------------------------------------------ helpers

    private static final String MONTHLY_15 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}";

    private static JsonNode summary(ApiClient client, String period) {
        ApiResponse response = client.get("/api/periods/" + period + "/summary");
        assertThat(response.status()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static List<String> names(JsonNode items) {
        List<String> names = new ArrayList<>();
        items.forEach(item -> names.add(item.get("name").asString()));
        return names;
    }

    private static List<String> reasons(JsonNode notCounted) {
        List<String> found = new ArrayList<>();
        notCounted.forEach(
                item ->
                        found.add(
                                item.get("name").asString() + " " + item.get("reason").asString()));
        return found;
    }

    private static UUID created(ApiResponse response, String what) {
        if (response.status() != 201) {
            throw new AssertionError("could not create " + what + ": " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static void income(ApiClient client, String amount) {
        created(
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s","schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """
                                .formatted(amount)),
                "an income source");
    }

    private static UUID bill(ApiClient client, String name, String amount, String schedule) {
        return created(
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s}"
                                .formatted(name, amount, schedule)),
                "a bill");
    }

    private static void envelope(ApiClient client, String name, String period, String amount) {
        created(
                client.post(
                        "/api/envelopes",
                        "{\"name\":\"%s\",\"period\":\"%s\",\"amount\":\"%s\"}"
                                .formatted(name, period, amount)),
                "an envelope");
    }

    private static UUID goal(ApiClient client, String body) {
        return created(client.post("/api/goals", body), "a goal");
    }
}
