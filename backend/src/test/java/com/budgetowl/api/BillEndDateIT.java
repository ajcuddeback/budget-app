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
 * A bill ends on a date, and projects nothing after it (#85, bills-and-income.md, "A bill ends on a
 * date").
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillEndDateIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** The car payment's last month: two months ahead. */
    private static YearMonth lastMonth() {
        return YearMonth.now(ZoneOffset.UTC).plusMonths(2);
    }

    /** The owner's case: the gym stops in June. */
    @Test
    void a_gym_that_stops_in_june_has_nothing_from_july() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), "\"endDate\":\"2099-06-30\"");

        ApiResponse one = household.owner().get("/api/bills/" + gym + "?period=2099-06");
        assertThat(one.stringField("endDate")).isEqualTo("2099-06-30");
        assertThat(one.body()).contains("\"ended\":false");
        assertThat(one.body()).contains("\"active\":true");

        assertThat(dueDates(household.owner(), "2099-06")).containsExactly("2099-06-05");
        assertThat(dueDates(household.owner(), "2099-07")).isEmpty();
        assertThat(household.owner().get("/api/bills?period=2099-07").stringField("total"))
                .isEqualTo("0.0000");
        assertThat(household.owner().get("/api/periods/2099-07/summary").stringField("bills"))
                .isEqualTo("0.0000");
        assertThat(household.owner().get("/api/periods/2099-06/summary").stringField("bills"))
                .isEqualTo("50.0000");
        // The date the schedule would fall on after the end is not an occurrence.
        assertThat(paid(household.owner(), gym, "2099-07-05").status()).isEqualTo(404);
    }

    @Test
    void an_end_date_that_has_gone_reads_as_ended_and_keeps_every_month_before_it() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), "\"endDate\":\"2000-03-31\"");

        ApiResponse one = household.owner().get("/api/bills/" + gym + "?period=2000-03");
        assertThat(one.body()).contains("\"ended\":true");
        assertThat(one.body()).as("ended is not retired").contains("\"active\":true");
        assertThat(dueDates(household.owner(), "2000-02")).containsExactly("2000-02-05");
        assertThat(dueDates(household.owner(), "2000-03")).containsExactly("2000-03-05");
        assertThat(dueDates(household.owner(), "2000-04")).isEmpty();
    }

    @Test
    void an_end_date_never_removes_a_recorded_occurrence_and_says_it_was_kept() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), null);
        assertThat(paid(household.owner(), gym, "2099-07-05").status()).isEqualTo(200);

        ApiResponse ended =
                household
                        .owner()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"endDate\":\"2099-06-30\"}");
        assertThat(ended.status()).isEqualTo(200);
        assertThat(ended.stringField("endDate")).isEqualTo("2099-06-30");

        JsonNode july = bills(household.owner(), "2099-07").get(0).get("occurrences");
        assertThat(july).hasSize(1);
        assertThat(july.get(0).get("status").asString()).isEqualTo("PAID");
        assertThat(july.get(0).get("afterEnd").asBoolean()).isTrue();
        assertThat(household.owner().get("/api/bills?period=2099-07").stringField("total"))
                .as("still counted as what was paid")
                .isEqualTo("50.0000");

        JsonNode june = bills(household.owner(), "2099-06").get(0).get("occurrences");
        assertThat(june.get(0).get("afterEnd").asBoolean()).isFalse();
    }

    @Test
    void a_payment_recorded_after_the_end_does_not_settle_an_occurrence_before_it() {
        Household household = seedHousehold();
        UUID lessons =
                create(
                        household.owner(),
                        "Lessons",
                        "{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"FRIDAY\"}",
                        null);
        // Fridays in March 2099: the 6th, 13th, 20th and 27th.
        assertThat(paid(household.owner(), lessons, "2099-03-27").status()).isEqualTo(200);

        household
                .owner()
                .patch("/api/bills/" + lessons, "{\"version\":0,\"endDate\":\"2099-03-15\"}");

        JsonNode march = bills(household.owner(), "2099-03").get(0).get("occurrences");
        assertThat(march).hasSize(3);
        assertThat(march.get(0).get("dueDate").asString()).isEqualTo("2099-03-06");
        assertThat(march.get(0).get("status").asString()).isEqualTo("DUE");
        assertThat(march.get(1).get("dueDate").asString()).isEqualTo("2099-03-13");
        assertThat(march.get(1).get("status").asString()).isEqualTo("DUE");
        assertThat(march.get(2).get("dueDate").asString()).isEqualTo("2099-03-27");
        assertThat(march.get(2).get("afterEnd").asBoolean()).isTrue();
    }

    /** CLAUDE.md #11: a phone a release behind saves a bill without the field. */
    @Test
    void an_edit_that_does_not_mention_the_end_date_keeps_it() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), "\"endDate\":\"2099-06-30\"");

        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + gym,
                                """
                                {"version":0,"name":"Climbing gym","expectedAmount":"55.00",
                                 "amountVaries":false,"startDate":null,"categoryId":null,
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":6}}
                                """);
        assertThat(renamed.status()).isEqualTo(200);
        assertThat(renamed.stringField("endDate")).isEqualTo("2099-06-30");
        assertThat(dueDates(household.owner(), "2099-07")).isEmpty();

        ApiResponse retired =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + gym,
                                "{\"version\":%d,\"active\":false}"
                                        .formatted(renamed.numberField("version")));
        ApiResponse restored =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + gym,
                                "{\"version\":%d,\"active\":true}"
                                        .formatted(retired.numberField("version")));
        assertThat(restored.stringField("endDate"))
                .as("retiring and restoring leave it")
                .isEqualTo("2099-06-30");
    }

    @Test
    void an_end_date_can_be_moved_and_removed() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), "\"endDate\":\"2099-06-30\"");

        ApiResponse moved =
                household
                        .owner()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"endDate\":\"2099-08-05\"}");
        assertThat(moved.stringField("endDate")).isEqualTo("2099-08-05");
        assertThat(dueDates(household.owner(), "2099-08")).containsExactly("2099-08-05");

        ApiResponse removed =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + gym,
                                "{\"version\":%d,\"endDate\":null}"
                                        .formatted(moved.numberField("version")));
        assertThat(removed.body()).contains("\"endDate\":null");
        assertThat(dueDates(household.owner(), "2100-01")).containsExactly("2100-01-05");
    }

    @Test
    void an_end_before_the_start_is_refused_naming_the_field_that_moved() {
        Household household = seedHousehold();
        ApiResponse early =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Gym","expectedAmount":"50.00","startDate":"2099-04-01",
                                 "endDate":"2099-03-31","schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                                """);
        assertThat(early.status()).isEqualTo(400);
        assertThat(early.body()).contains("endDate");

        UUID gym = create(household.owner(), "Gym", monthly(5), "\"endDate\":\"2099-06-30\"");
        ApiResponse startMoved =
                household
                        .owner()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"startDate\":\"2099-07-01\"}");
        assertThat(startMoved.status()).isEqualTo(400);
        assertThat(startMoved.body()).contains("startDate");

        ApiResponse outside =
                household
                        .owner()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"endDate\":\"10000-01-01\"}");
        assertThat(outside.status()).isEqualTo(400);
    }

    @Test
    void an_irregular_bill_takes_no_record_after_its_end() {
        Household household = seedHousehold();
        UUID vet =
                create(
                        household.owner(),
                        "Vet",
                        "{\"kind\":\"IRREGULAR\"}",
                        "\"endDate\":\"2099-04-30\"");

        assertThat(paid(household.owner(), vet, "2099-04-30").status()).isEqualTo(200);
        assertThat(paid(household.owner(), vet, "2099-05-01").status()).isEqualTo(404);
    }

    @Test
    void a_one_time_bill_takes_no_end_date() {
        Household household = seedHousehold();
        UUID fee =
                create(
                        household.owner(),
                        "Passport",
                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"2099-05-10\"}",
                        "\"endDate\":\"2099-04-30\"");

        ApiResponse one = household.owner().get("/api/bills/" + fee + "?period=2099-05");
        assertThat(one.body()).contains("\"endDate\":null");
        assertThat(dueDates(household.owner(), "2099-05")).containsExactly("2099-05-10");
    }

    /** "In bills" means this month's bills carried it: an ended bill carries nothing. */
    @Test
    void after_a_bill_that_pays_a_debt_ends_its_minimum_is_counted_on_its_own() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Car payment","expectedAmount":"400.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":12},
                                 "endDate":"%s",
                                 "paysOffDebt":{"create":{"type":"CAR_LOAN",
                                  "balance":"18400.00","balanceDate":"2026-01-01","apr":"6.4"}}}
                                """
                                        .formatted(lastMonth().atEndOfMonth()));
        assertThat(created.status()).isEqualTo(201);

        // Months ahead, before the payoff plan clears the loan (ADR-0081).
        ApiResponse june = household.owner().get("/api/periods/" + lastMonth() + "/summary");
        assertThat(june.stringField("bills")).isEqualTo("400.0000");
        assertThat(june.stringField("debtMinimumsNotInBills")).isEqualTo("0.0000");

        ApiResponse july =
                household.owner().get("/api/periods/" + lastMonth().plusMonths(1) + "/summary");
        assertThat(july.stringField("bills")).isEqualTo("0.0000");
        assertThat(july.stringField("debtMinimumsNotInBills")).isEqualTo("400.0000");
    }

    @Test
    void a_viewer_cannot_end_a_bill() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), null);

        ApiResponse refused =
                household
                        .viewer()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"endDate\":\"2099-06-30\"}");

        assertThat(refused.status()).isEqualTo(403);
    }

    // ------------------------------------------------------------------------------- internals

    private static String monthly(int day) {
        return "{\"kind\":\"MONTHLY\",\"dayOfMonth\":" + day + "}";
    }

    private UUID create(ApiClient client, String name, String schedule, String extra) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"50.00\",\"schedule\":%s%s}"
                                .formatted(name, schedule, extra == null ? "" : "," + extra));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private ApiResponse paid(ApiClient client, UUID bill, String date) {
        return client.put("/api/bills/" + bill + "/occurrences/" + date, "{\"status\":\"PAID\"}");
    }

    private JsonNode bills(ApiClient client, String period) {
        ApiResponse response = client.get("/api/bills?period=" + period);
        assertThat(response.status()).isEqualTo(200);
        return JSON.readTree(response.body()).get("content");
    }

    private List<String> dueDates(ApiClient client, String period) {
        List<String> dates = new ArrayList<>();
        for (JsonNode bill : bills(client, period)) {
            for (JsonNode occurrence : bill.get("occurrences")) {
                dates.add(occurrence.get("dueDate").asString());
            }
        }
        return dates;
    }
}
