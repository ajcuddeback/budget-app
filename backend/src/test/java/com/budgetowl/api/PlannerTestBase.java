package com.budgetowl.api;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared setup for the planner's integration tests: a household with a plan worth comparing, and
 * the handful of calls every test makes.
 *
 * <p>Months are relative to now, because a comparison may only name this month or up to 24 months
 * ahead; nothing here depends on which month it is.
 */
abstract class PlannerTestBase extends ApiTestBase {

    protected static final JsonMapper JSON = JsonMapper.builder().build();

    protected static YearMonth now() {
        return YearMonth.now(ZoneOffset.UTC);
    }

    protected static final String MONTHLY_1 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}";

    protected static final String MONTHLY_15 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}";

    /** What the demo household's plan is made of, by id. */
    protected record Plan(UUID salary, UUID rent, UUID phone, UUID carPayment, UUID groceries) {}

    /**
     * Income of 2,400, rent 900 and a phone bill of 30, a car payment of 342 that is also the car
     * loan's minimum, a Visa at 185 a month, a Groceries envelope of 400 in each of the next
     * months, and a goal setting aside 110.
     */
    protected Plan seedPlan(ApiClient owner) {
        UUID salary =
                created(
                        owner.post(
                                "/api/income",
                                "{\"name\":\"Salary\",\"amount\":\"2400.00\",\"schedule\":"
                                        + MONTHLY_1
                                        + "}"),
                        "income");
        UUID rent = bill(owner, "Rent", "900.00", MONTHLY_1);
        UUID phone = bill(owner, "Phone", "30.00", MONTHLY_15);
        UUID carPayment = bill(owner, "Car payment", "342.00", MONTHLY_15);
        createDebt(owner, "Car loan", "10650.00", "6.400", "342.00", carPayment);
        createDebt(owner, "Visa", "6180.00", "22.900", "185.00", null);
        UUID groceries = null;
        for (int ahead = 0; ahead <= 4; ahead++) {
            UUID id = envelope(owner, "Groceries", now().plusMonths(ahead).toString(), "400.00");
            groceries = groceries == null ? id : groceries;
        }
        created(
                owner.post(
                        "/api/goals",
                        "{\"name\":\"Japan\",\"targetAmount\":\"3500\",\"monthlyContribution\":\"110\"}"),
                "goal");
        return new Plan(salary, rent, phone, carPayment, groceries);
    }

    protected static UUID created(ApiResponse response, String what) {
        if (response.status() != 201) {
            throw new AssertionError("could not create " + what + ": " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    protected static UUID bill(ApiClient client, String name, String amount, String schedule) {
        return created(
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s}"
                                .formatted(name, amount, schedule)),
                "a bill");
    }

    protected static UUID envelope(ApiClient client, String name, String period, String amount) {
        return created(
                client.post(
                        "/api/envelopes",
                        "{\"name\":\"%s\",\"period\":\"%s\",\"amount\":\"%s\"}"
                                .formatted(name, period, amount)),
                "an envelope");
    }

    protected static UUID scenario(ApiClient client, String name) {
        return created(
                client.post("/api/scenarios", "{\"name\":\"%s\"}".formatted(name)), "a scenario");
    }

    protected static ApiResponse addChange(
            ApiClient client,
            UUID scenario,
            String kind,
            String targetType,
            UUID targetId,
            String payload) {
        return client.post(
                "/api/scenarios/" + scenario + "/changes",
                "{\"kind\":\"%s\",\"targetType\":\"%s\",\"targetId\":%s,\"payload\":%s}"
                        .formatted(
                                kind,
                                targetType,
                                targetId == null ? "null" : "\"" + targetId + "\"",
                                payload));
    }

    protected static UUID change(
            ApiClient client,
            UUID scenario,
            String kind,
            String targetType,
            UUID targetId,
            String payload) {
        return created(addChange(client, scenario, kind, targetType, targetId, payload), "change");
    }

    protected static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    protected static JsonNode ok(ApiResponse response) {
        if (response.status() != 200) {
            throw new AssertionError(
                    "expected 200, got " + response.status() + ": " + response.body());
        }
        return json(response);
    }

    protected static JsonNode comparison(ApiClient client, UUID scenario, YearMonth month) {
        return ok(client.get("/api/scenarios/" + scenario + "/comparison?month=" + month));
    }

    protected static JsonNode summary(ApiClient client, YearMonth month) {
        return ok(client.get("/api/periods/" + month + "/summary"));
    }

    /** The money fields of a month, the same ones in a summary and in a comparison column. */
    protected static final String[] FIGURES = {
        "income",
        "billsExcludingDebts",
        "envelopesAllocated",
        "debtPayments",
        "goalsSetAside",
        "committed",
        "left",
        "overPlan",
        "notInPlan"
    };
}
