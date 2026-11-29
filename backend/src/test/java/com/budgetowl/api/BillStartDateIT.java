package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A bill starts on a date, and projects nothing before it (bills-and-income.md, "A bill starts on a
 * date").
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillStartDateIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The owner's case: every other Thursday counting from 24 December 2026, set up in November. It
     * fell due on 12 and 26 November and on 10 December, a fortnight before it began.
     */
    @Test
    void a_fortnightly_bill_counting_from_christmas_eve_has_nothing_before_it() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Childcare","expectedAmount":"90.00","schedule":
                                 {"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY",
                                  "anchorDate":"2026-12-24"}}
                                """);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("startDate")).isEqualTo("2026-12-24");

        assertThat(dueDates(household.owner(), "2026-11")).isEmpty();
        assertThat(dueDates(household.owner(), "2026-12")).containsExactly("2026-12-24");
        assertThat(dueDates(household.owner(), "2027-01"))
                .containsExactly("2027-01-07", "2027-01-21");

        ApiResponse november = household.owner().get("/api/periods/2026-11/summary");
        assertThat(november.stringField("bills")).isEqualTo("0.0000");
        assertThat(november.stringField("left")).isEqualTo("0.0000");
    }

    @Test
    void any_cadence_can_start_on_a_date_and_a_month_before_it_carries_nothing() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), "\"startDate\":\"2099-04-05\"");

        assertThat(dueDates(household.owner(), "2099-03")).isEmpty();
        assertThat(household.owner().get("/api/bills?period=2099-03").stringField("total"))
                .isEqualTo("0.0000");
        assertThat(dueDates(household.owner(), "2099-04")).containsExactly("2099-04-05");
        // The date the schedule falls on before the start is not an occurrence.
        assertThat(paid(household.owner(), gym, "2099-03-05").status()).isEqualTo(404);
    }

    @Test
    void a_start_date_never_removes_a_recorded_occurrence_and_says_it_was_kept() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), null);
        assertThat(paid(household.owner(), gym, "2099-03-05").status()).isEqualTo(200);

        ApiResponse moved =
                household
                        .owner()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"startDate\":\"2099-04-05\"}");
        assertThat(moved.status()).isEqualTo(200);

        JsonNode march = bills(household.owner(), "2099-03").get(0).get("occurrences");
        assertThat(march).hasSize(1);
        assertThat(march.get(0).get("dueDate").asString()).isEqualTo("2099-03-05");
        assertThat(march.get(0).get("status").asString()).isEqualTo("PAID");
        assertThat(march.get(0).get("beforeStart").asBoolean()).isTrue();
        assertThat(household.owner().get("/api/bills?period=2099-03").stringField("total"))
                .as("still counted as what was paid")
                .isEqualTo("50.0000");
    }

    @Test
    void a_payment_recorded_before_a_fortnightly_start_does_not_settle_its_first_payment() {
        Household household = seedHousehold();
        UUID childcare =
                create(
                        household.owner(),
                        "Childcare",
                        "{\"kind\":\"FORTNIGHTLY\",\"dayOfWeek\":\"FRIDAY\","
                                + "\"anchorDate\":\"2099-03-06\"}",
                        null);
        assertThat(paid(household.owner(), childcare, "2099-03-06").status()).isEqualTo(200);

        // The first payment moves two weeks later, so the paid 6th is before the bill starts.
        ApiResponse moved =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + childcare,
                                """
                                {"version":0,"schedule":{"kind":"FORTNIGHTLY",
                                 "dayOfWeek":"FRIDAY","anchorDate":"2099-03-20"}}
                                """);
        assertThat(moved.stringField("startDate")).isEqualTo("2099-03-20");

        JsonNode march = bills(household.owner(), "2099-03").get(0).get("occurrences");
        assertThat(march).hasSize(2);
        assertThat(march.get(0).get("beforeStart").asBoolean()).isTrue();
        assertThat(march.get(1).get("dueDate").asString()).isEqualTo("2099-03-20");
        assertThat(march.get(1).get("status").asString()).isEqualTo("DUE");
    }

    @Test
    void a_fortnightly_start_is_never_before_its_first_payment() {
        Household household = seedHousehold();
        ApiResponse early =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Childcare","expectedAmount":"50.00","startDate":"2099-01-01",
                                 "schedule":{"kind":"FORTNIGHTLY","dayOfWeek":"FRIDAY",
                                  "anchorDate":"2099-03-06"}}
                                """);
        assertThat(early.stringField("startDate")).isEqualTo("2099-03-06");

        UUID id = UUID.fromString(early.stringField("id"));
        ApiResponse cleared =
                household.owner().patch("/api/bills/" + id, "{\"version\":0,\"startDate\":null}");
        assertThat(cleared.stringField("startDate")).isEqualTo("2099-03-06");

        ApiResponse later =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + id,
                                "{\"version\":%d,\"startDate\":\"2099-04-03\"}"
                                        .formatted(cleared.numberField("version")));
        assertThat(later.stringField("startDate")).isEqualTo("2099-04-03");
        assertThat(dueDates(household.owner(), "2099-03")).isEmpty();
    }

    @Test
    void an_irregular_bill_takes_no_record_before_its_start() {
        Household household = seedHousehold();
        UUID vet =
                create(
                        household.owner(),
                        "Vet",
                        "{\"kind\":\"IRREGULAR\"}",
                        "\"startDate\":\"2099-04-01\"");

        assertThat(paid(household.owner(), vet, "2099-03-31").status()).isEqualTo(404);
        assertThat(paid(household.owner(), vet, "2099-04-01").status()).isEqualTo(200);
    }

    @Test
    void a_start_date_outside_the_calendar_is_refused_naming_it() {
        Household household = seedHousehold();
        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Gym","expectedAmount":"50.00","startDate":"1899-12-31",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                                """);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("startDate");
    }

    @Test
    void a_bill_with_no_start_date_projects_exactly_as_before() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Gym","expectedAmount":"50.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                                """);

        assertThat(created.body()).contains("\"startDate\":null");
        assertThat(dueDates(household.owner(), "1990-01")).containsExactly("1990-01-05");
    }

    @Test
    void a_viewer_cannot_move_a_start_date() {
        Household household = seedHousehold();
        UUID gym = create(household.owner(), "Gym", monthly(5), null);

        ApiResponse refused =
                household
                        .viewer()
                        .patch("/api/bills/" + gym, "{\"version\":0,\"startDate\":\"2099-04-05\"}");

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
