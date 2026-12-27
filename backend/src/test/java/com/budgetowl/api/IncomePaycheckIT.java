package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Paychecks, dated pay terms and hourly pay, over real HTTP against real PostgreSQL (ADR-0044).
 *
 * <p>The Fridays of February and March 2099 are the 6th, 13th, 20th and 27th; April's are the 3rd,
 * 10th, 17th and 24th.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"IncomeService#undo"},
        writers = {com.budgetowl.income.service.IncomeService.class})
class IncomePaycheckIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String WEEKLY = "{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"FRIDAY\"}";

    @Test
    void a_raise_from_a_date_leaves_the_paychecks_before_it_alone() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);

        assertThat(
                        patch(
                                        household,
                                        wages,
                                        "\"amount\":\"600.00\",\"effectiveFrom\":\"2099-03-13\"")
                                .status())
                .isEqualTo(200);

        assertThat(total(household, "2099-02")).isEqualTo("2000.0000");
        JsonNode march = source(household, "2099-03");
        assertThat(march.get("expectedForPeriod").asString()).isEqualTo("2300.0000");
        assertThat(march.get("paychecks").get(0).get("plannedAmount").asString())
                .isEqualTo("500.0000");
        assertThat(march.get("paychecks").get(1).get("plannedAmount").asString())
                .isEqualTo("600.0000");
        assertThat(march.get("amount").asString())
                .as("the terms in effect at the month's end")
                .isEqualTo("600.0000");
    }

    @Test
    void a_change_with_no_date_starts_today_as_an_older_client_sends_it() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String lastMonth = today.minusMonths(1).toString().substring(0, 7);
        long before = paychecksIn(household, lastMonth);

        assertThat(patch(household, wages, "\"amount\":\"650.00\"").status()).isEqualTo(200);

        assertThat(new BigDecimal(total(household, lastMonth)))
                .as("last month keeps the pay it had")
                .isEqualByComparingTo(BigDecimal.valueOf(500L * before));
        assertThat(total(household, "2099-03")).isEqualTo("2600.0000");
    }

    @Test
    void an_hourly_wage_plans_the_low_end_and_says_the_range() {
        Household household = seedHousehold();
        create(
                household.owner(),
                "\"payKind\":\"HOURLY\",\"hourlyRate\":\"18.50\",\"minHours\":\"20\","
                        + "\"maxHours\":\"40\"",
                WEEKLY);

        JsonNode march = source(household, "2099-03");
        assertThat(march.get("payKind").asString()).isEqualTo("HOURLY");
        assertThat(march.get("amount").asString())
                .as("an older client shows the low-end paycheck")
                .isEqualTo("370.0000");
        assertThat(march.get("maxAmount").asString()).isEqualTo("740.0000");
        assertThat(march.get("hourlyRate").asString()).isEqualTo("18.5000");
        assertThat(march.get("minHours").asString()).isEqualTo("20.00");
        assertThat(march.get("expectedForPeriod").asString()).isEqualTo("1480.0000");
        assertThat(summaryIncome(household, "2099-03")).isEqualTo("1480.0000");
    }

    @Test
    void a_fortnightly_hourly_paycheck_covers_two_weeks_and_a_monthly_one_fifty_two_twelfths() {
        Household household = seedHousehold();
        String hourly =
                "\"payKind\":\"HOURLY\",\"hourlyRate\":\"10.00\",\"minHours\":\"30\","
                        + "\"maxHours\":\"30\"";
        create(
                household.owner(),
                hourly,
                "{\"kind\":\"FORTNIGHTLY\",\"dayOfWeek\":\"FRIDAY\",\"anchorDate\":\"2099-03-06\"}");
        create(household.owner(), hourly, "{\"kind\":\"MONTHLY\",\"dayOfMonth\":28}", "Monthly");

        JsonNode content = list(household, "2099-03").get("content");
        assertThat(content.get(0).get("amount").asString()).isEqualTo("1300.0000");
        assertThat(content.get(1).get("amount").asString()).isEqualTo("600.0000");
    }

    @Test
    void a_received_paycheck_counts_what_arrived_and_undo_puts_the_plan_back() {
        Household household = seedHousehold();
        UUID wages =
                create(
                        household.owner(),
                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"18.50\",\"minHours\":\"20\","
                                + "\"maxHours\":\"40\"",
                        WEEKLY);

        ApiResponse received =
                household
                        .owner()
                        .put(
                                "/api/income/" + wages + "/paychecks/2099-03-06",
                                "{\"receivedAmount\":\"612.50\"}");
        assertThat(received.status()).isEqualTo(200);
        assertThat(received.stringField("plannedAmount")).isEqualTo("370.0000");
        assertThat(received.stringField("receivedAmount")).isEqualTo("612.5000");

        assertThat(total(household, "2099-03")).isEqualTo("1722.5000");
        assertThat(summaryIncome(household, "2099-03"))
                .as("what's left reads the same figure")
                .isEqualTo("1722.5000");

        assertThat(
                        household
                                .owner()
                                .delete("/api/income/" + wages + "/paychecks/2099-03-06")
                                .status())
                .isEqualTo(204);
        assertThat(total(household, "2099-03")).isEqualTo("1480.0000");
    }

    @Test
    void received_with_no_amount_is_the_plan_and_saying_it_twice_is_one_row() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);
        String path = "/api/income/" + wages + "/paychecks/2099-03-13";

        assertThat(household.owner().put(path, "{}").stringField("receivedAmount"))
                .isEqualTo("500.0000");
        assertThat(household.owner().put(path, "{}").status()).isEqualTo(200);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM income_receipts", Long.class))
                .isEqualTo(1);
        assertThat(source(household, "2099-03").get("paychecks").get(1).get("received").asBoolean())
                .isTrue();
    }

    @Test
    void a_date_the_source_does_not_pay_on_is_not_a_paycheck() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);

        assertThat(
                        household
                                .owner()
                                .put("/api/income/" + wages + "/paychecks/2099-03-12", "{}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .delete("/api/income/" + wages + "/paychecks/2099-03-13")
                                .status())
                .as("nothing received there to undo")
                .isEqualTo(404);
    }

    @Test
    void retiring_with_an_end_date_keeps_the_paychecks_up_to_it() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);

        assertThat(patch(household, wages, "\"active\":false,\"endDate\":\"2099-03-13\"").status())
                .isEqualTo(200);

        JsonNode march = list(household, "2099-03", false);
        assertThat(march.get("total").asString()).isEqualTo("1000.0000");
        assertThat(march.get("content").get(0).get("active").asBoolean())
                .as("listed, retired, in a month it paid in")
                .isFalse();
        assertThat(total(household, "2099-04")).isEqualTo("0.0000");
        assertThat(list(household, "2099-04", false).get("content")).isEmpty();
        assertThat(
                        household
                                .owner()
                                .put("/api/income/" + wages + "/paychecks/2099-03-13", "{}")
                                .status())
                .as("a paycheck before the end date can still be received")
                .isEqualTo(200);
        assertThat(
                        household
                                .owner()
                                .put("/api/income/" + wages + "/paychecks/2099-03-20", "{}")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void a_source_retired_with_no_end_date_before_end_dates_existed_counts_nowhere() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);
        jdbc.update("UPDATE income_sources SET active = false WHERE id = ?", wages);

        assertThat(total(household, "2099-03")).isEqualTo("0.0000");
        assertThat(total(household, "2000-03")).isEqualTo("0.0000");
    }

    @Test
    void a_start_date_holds_back_the_paychecks_before_it() {
        Household household = seedHousehold();
        create(household.owner(), "\"amount\":\"500.00\",\"startDate\":\"2099-03-10\"", WEEKLY);

        assertThat(total(household, "2099-02")).isEqualTo("0.0000");
        assertThat(total(household, "2099-03")).isEqualTo("1500.0000");
    }

    @Test
    void a_paycheck_can_name_its_deposit_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", "4321");
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);
        UUID deposit = createTransaction(household.owner(), current, "2099-03-06", "498.00", null);
        UUID spend = createTransaction(household.owner(), current, "2099-03-06", "-20.00", null);

        ApiResponse linked =
                household
                        .owner()
                        .put(
                                "/api/income/" + wages + "/paychecks/2099-03-06",
                                "{\"receivedAmount\":\"498.00\",\"transactionId\":\""
                                        + deposit
                                        + "\"}");
        assertThat(linked.status()).isEqualTo(200);
        assertThat(linked.stringField("transactionId")).isEqualTo(deposit.toString());

        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/income/" + wages + "/paychecks/2099-03-13",
                                        "{\"transactionId\":\"" + deposit + "\"}")
                                .status())
                .as("one deposit is one paycheck")
                .isEqualTo(409);
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/income/" + wages + "/paychecks/2099-03-13",
                                        "{\"transactionId\":\"" + spend + "\"}")
                                .status())
                .as("money out is not a paycheck")
                .isEqualTo(400);
    }

    @Test
    void terms_that_do_not_add_up_are_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);

        assertRefused(
                patch(
                        household,
                        wages,
                        "\"payKind\":\"HOURLY\",\"amount\":\"1.00\","
                                + "\"hourlyRate\":\"10\",\"minHours\":\"1\",\"maxHours\":\"2\""),
                "amount");
        assertRefused(
                patch(
                        household,
                        wages,
                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"10\","
                                + "\"minHours\":\"30\",\"maxHours\":\"20\""),
                "minHours");
        assertRefused(
                patch(
                        household,
                        wages,
                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"10\","
                                + "\"minHours\":\"30\",\"maxHours\":\"169\""),
                "maxHours");
        assertRefused(patch(household, wages, "\"hourlyRate\":\"10\""), "hourlyRate");
        assertRefused(patch(household, wages, "\"effectiveFrom\":\"2099-03-13\""), "effectiveFrom");
        assertRefused(patch(household, wages, "\"endDate\":\"2099-03-13\""), "endDate");
        assertThat(
                        patch(
                                        household,
                                        wages,
                                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"1000000\","
                                                + "\"minHours\":\"1\",\"maxHours\":\"2\"")
                                .status())
                .isEqualTo(400);
        assertThat(total(household, "2099-03")).isEqualTo("2000.0000");
    }

    @Test
    void a_viewer_sees_paychecks_and_receives_none() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);

        assertThat(
                        household
                                .viewer()
                                .put("/api/income/" + wages + "/paychecks/2099-03-06", "{}")
                                .status())
                .isEqualTo(403);
        assertThat(household.viewer().get("/api/income?period=2099-03").body())
                .contains("\"paychecks\":[");
    }

    @Test
    void an_end_date_before_a_received_paycheck_is_refused_naming_it() {
        Household household = seedHousehold();
        UUID wages =
                create(
                        household.owner(),
                        "\"amount\":\"500.00\"",
                        "{\"kind\":\"FORTNIGHTLY\",\"dayOfWeek\":\"FRIDAY\","
                                + "\"anchorDate\":\"2099-03-06\"}");
        assertThat(
                        household
                                .owner()
                                .put("/api/income/" + wages + "/paychecks/2099-03-20", "{}")
                                .status())
                .isEqualTo(200);

        ApiResponse retired =
                patch(household, wages, "\"active\":false,\"endDate\":\"2099-03-10\"");
        assertThat(retired.status()).as(retired.body()).isEqualTo(409);
        assertThat(retired.stringField("code")).isEqualTo("income-receipt-outside-dates");
        assertThat(retired.body())
                .contains("\"payDate\":\"2099-03-20\"")
                .contains("\"field\":\"endDate\"");

        ApiResponse started = patch(household, wages, "\"startDate\":\"2099-03-21\"");
        assertThat(started.status()).as(started.body()).isEqualTo(409);
        assertThat(started.body()).contains("\"field\":\"startDate\"");

        JsonNode march = source(household, "2099-03");
        assertThat(march.get("active").asBoolean()).isTrue();
        assertThat(march.get("expectedForPeriod").asString()).isEqualTo("1000.0000");
    }

    @Test
    void an_amount_alone_against_hourly_pay_asks_for_a_newer_app_and_changes_nothing() {
        Household household = seedHousehold();
        UUID wages =
                create(
                        household.owner(),
                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"18.50\",\"minHours\":\"20\","
                                + "\"maxHours\":\"40\"",
                        WEEKLY);

        ApiResponse refused = patch(household, wages, "\"amount\":\"600.00\"");
        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("income-pay-kind-required");
        assertThat(refused.stringField("title")).contains("Update the app");
        assertThat(source(household, "2099-03").get("payKind").asString()).isEqualTo("HOURLY");

        assertThat(patch(household, wages, "\"payKind\":\"FIXED\",\"amount\":\"600.00\"").status())
                .as("a client that names the kind may still change it")
                .isEqualTo(200);
    }

    @Test
    void a_date_outside_1900_to_9999_is_refused_naming_its_field() {
        Household household = seedHousehold();
        UUID wages = create(household.owner(), "\"amount\":\"500.00\"", WEEKLY);
        UUID rent =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/bills",
                                        "{\"name\":\"Rent\",\"expectedAmount\":\"900.00\","
                                                + "\"schedule\":{\"kind\":\"MONTHLY\","
                                                + "\"dayOfMonth\":1}}")
                                .stringField("id"));

        for (String date : List.of("0001-01-01", "+5874898-01-01")) {
            assertRefused(
                    patch(
                            household,
                            wages,
                            "\"amount\":\"600.00\",\"effectiveFrom\":\"" + date + "\""),
                    "effectiveFrom");
            assertRefused(
                    patch(household, wages, "\"active\":false,\"endDate\":\"" + date + "\""),
                    "endDate");
            assertRefused(patch(household, wages, "\"startDate\":\"" + date + "\""), "startDate");
            assertRefused(
                    household
                            .owner()
                            .post(
                                    "/api/income",
                                    "{\"name\":\"Later\",\"amount\":\"1.00\",\"schedule\":"
                                            + WEEKLY
                                            + ",\"startDate\":\""
                                            + date
                                            + "\"}"),
                    "startDate");
            assertRefused(
                    household.owner().put("/api/income/" + wages + "/paychecks/" + date, "{}"),
                    "payDate");
            assertRefused(
                    household.owner().delete("/api/income/" + wages + "/paychecks/" + date),
                    "payDate");
            assertRefused(
                    household
                            .owner()
                            .put(
                                    "/api/bills/" + rent + "/occurrences/" + date,
                                    "{\"status\":\"PAID\"}"),
                    "dueDate");
            assertRefused(
                    household.owner().delete("/api/bills/" + rent + "/occurrences/" + date),
                    "dueDate");
        }
        assertThat(total(household, "2099-03")).isEqualTo("2000.0000");
    }

    @Test
    void a_terms_only_change_moves_the_version_so_a_second_writer_holding_it_is_refused() {
        Household household = seedHousehold();
        UUID wages =
                create(
                        household.owner(),
                        "\"payKind\":\"HOURLY\",\"hourlyRate\":\"18.50\",\"minHours\":\"20\","
                                + "\"maxHours\":\"40\"",
                        WEEKLY);
        long read =
                household
                        .owner()
                        .get("/api/income/" + wages + "?period=2099-03")
                        .numberField("version");

        // The low end is unchanged, so the row's own columns, the amount mirror included, are too.
        ApiResponse first =
                household
                        .owner()
                        .patch(
                                "/api/income/" + wages,
                                "{\"payKind\":\"HOURLY\",\"hourlyRate\":\"18.50\","
                                        + "\"minHours\":\"20\",\"maxHours\":\"45\",\"version\":"
                                        + read
                                        + "}");
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(first.numberField("version")).isEqualTo(read + 1);

        ApiResponse second =
                household
                        .member()
                        .patch(
                                "/api/income/" + wages,
                                "{\"name\":\"Shifts\",\"version\":" + read + "}");
        assertThat(second.status()).as(second.body()).isEqualTo(409);
        assertThat(second.stringField("code")).isEqualTo("stale-version");
    }

    // ------------------------------------------------------------------------------- internals

    private UUID create(ApiClient client, String terms, String schedule) {
        return create(client, terms, schedule, "Wages");
    }

    private UUID create(ApiClient client, String terms, String schedule, String name) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        "{\"name\":\"%s\",%s,\"schedule\":%s}".formatted(name, terms, schedule));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private ApiResponse patch(Household household, UUID id, String fields) {
        long version =
                household
                        .owner()
                        .get("/api/income/" + id + "?period=2099-03")
                        .numberField("version");
        return household
                .owner()
                .patch("/api/income/" + id, "{" + fields + ",\"version\":" + version + "}");
    }

    private static void assertRefused(ApiResponse response, String field) {
        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("\"field\":\"" + field + "\"");
    }

    private JsonNode list(Household household, String period) {
        return list(household, period, true);
    }

    private JsonNode list(Household household, String period, boolean includeInactive) {
        return JSON.readTree(
                household
                        .owner()
                        .get("/api/income?period=" + period + "&includeInactive=" + includeInactive)
                        .body());
    }

    private JsonNode source(Household household, String period) {
        return list(household, period).get("content").get(0);
    }

    private String total(Household household, String period) {
        return list(household, period).get("total").asString();
    }

    private long paychecksIn(Household household, String period) {
        return source(household, period).get("dates").size();
    }

    private String summaryIncome(Household household, String period) {
        return household.owner().get("/api/periods/" + period + "/summary").stringField("income");
    }
}
