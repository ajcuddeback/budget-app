package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The weekly check-in sees a bill every few months in the weeks it falls due and in no other
 * (#210), and an irregular bill not at all until it is paid: it has no date to be late on.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CheckInEveryFewMonthsIT extends CheckInTestBase {

    @Test
    void a_quarterly_bill_due_this_week_is_asked_about_and_one_due_next_month_is_not() {
        Canvas canvas = canvasWeek();
        ApiClient owner = canvas.household().owner();
        // First due in May: August 19, in week 34 and past by its Friday.
        UUID water = quarterly(owner, "Water", "2026-05-19");
        // First due in June: September 19, nothing in August.
        UUID insurance = quarterly(owner, "Insurance", "2026-06-19");
        UUID vet =
                UUID.fromString(
                        ok(
                                        owner.post(
                                                "/api/bills",
                                                "{\"name\":\"Vet\",\"expectedAmount\":\"250.00\","
                                                        + "\"schedule\":{\"kind\":\"IRREGULAR\"}}"),
                                        201)
                                .stringField("id"));

        ok(owner.put(W34, null), 201);
        JsonNode week = json(owner.get(W34));

        assertThat(item(week, "bill." + water + ".2026-08-19"))
                .as("the quarterly bill's August date, overdue on Friday")
                .isNotNull();
        assertThat(asksAbout(week, insurance)).as("not due in August").isFalse();
        assertThat(asksAbout(week, vet)).as("an irregular bill is never late").isFalse();
    }

    private UUID quarterly(ApiClient owner, String name, String firstDue) {
        return UUID.fromString(
                ok(
                                owner.post(
                                        "/api/bills",
                                        ("{\"name\":\"%s\",\"expectedAmount\":\"120.00\","
                                                        + "\"schedule\":{\"kind\":\"EVERY_N_MONTHS\","
                                                        + "\"everyMonths\":3,\"anchorDate\":\"%s\"}}")
                                                .formatted(name, firstDue)),
                                201)
                        .stringField("id"));
    }

    private static boolean asksAbout(JsonNode week, UUID bill) {
        for (JsonNode step : week.get("steps")) {
            for (JsonNode item : step.get("items")) {
                if (item.get("itemKey").asString().startsWith("bill." + bill)) {
                    return true;
                }
            }
        }
        return false;
    }
}
