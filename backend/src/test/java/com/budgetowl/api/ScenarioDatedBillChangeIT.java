package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * A scenario changes a bill's amount from a date and ends a bill on a date, by the real bill's own
 * rules (#85, planner.md, "Dated bill changes"): no planner-only copy of the maths, and applying
 * the change writes the dated row or the end date the bill form would.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioDatedBillChangeIT extends PlannerTestBase {

    @Test
    void rent_up_from_a_month_changes_that_month_and_after_and_not_the_months_before() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up in March");
        change(
                owner,
                scenario,
                "EDIT",
                "BILL",
                plan.rent(),
                "{\"expectedAmount\":\"1000.00\",\"effectiveFrom\":\"%s-01\"}"
                        .formatted(now().plusMonths(3)));

        assertThat(difference(owner, scenario, now().plusMonths(2))).isEqualTo("0.0000");
        assertThat(difference(owner, scenario, now().plusMonths(3))).isEqualTo("-100.0000");
        assertThat(difference(owner, scenario, now().plusMonths(4))).isEqualTo("-100.0000");
        JsonNode line = line(comparison(owner, scenario, now().plusMonths(3)).get("bills"), "Rent");
        assertThat(line.get("real").asString()).isEqualTo("900.0000");
        assertThat(line.get("scenario").asString()).isEqualTo("1000.0000");
        assertThat(line.get("mark").asString()).isEqualTo("EDITED");
    }

    /** The real rule: a change from a date replaces only the rows from that date on. */
    @Test
    void a_scenario_change_from_a_date_keeps_a_real_change_scheduled_before_it() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        ApiResponse scheduled =
                owner.patch(
                        "/api/bills/" + plan.rent(),
                        "{\"version\":0,\"expectedAmount\":\"950.00\",\"effectiveFrom\":\"%s-01\"}"
                                .formatted(now().plusMonths(2)));
        assertThat(scheduled.status()).isEqualTo(200);
        UUID scenario = scenario(owner, "Rent up again");
        change(
                owner,
                scenario,
                "EDIT",
                "BILL",
                plan.rent(),
                "{\"expectedAmount\":\"1000.00\",\"effectiveFrom\":\"%s-01\"}"
                        .formatted(now().plusMonths(4)));

        JsonNode third =
                line(comparison(owner, scenario, now().plusMonths(3)).get("bills"), "Rent");
        assertThat(third.get("real").asString()).isEqualTo("950.0000");
        assertThat(third.get("scenario").asString())
                .as("the real 950 from month two still holds before the scenario's date")
                .isEqualTo("950.0000");
        JsonNode fifth =
                line(comparison(owner, scenario, now().plusMonths(5)).get("bills"), "Rent");
        assertThat(fifth.get("scenario").asString()).isEqualTo("1000.0000");
    }

    @Test
    void a_gym_that_stops_in_a_month_frees_its_amount_from_the_month_after() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Phone stops");
        YearMonth last = now().plusMonths(2);
        change(
                owner,
                scenario,
                "EDIT",
                "BILL",
                plan.phone(),
                "{\"endDate\":\"%s\"}".formatted(last.atEndOfMonth()));

        assertThat(difference(owner, scenario, last)).isEqualTo("0.0000");
        assertThat(difference(owner, scenario, last.plusMonths(1))).isEqualTo("30.0000");
        JsonNode line = line(comparison(owner, scenario, last.plusMonths(1)).get("bills"), "Phone");
        assertThat(line.get("real").asString()).isEqualTo("30.0000");
        assertThat(line.get("scenario").asString()).isEqualTo("0.0000");
        assertThat(line.get("mark").asString()).isEqualTo("EDITED");
    }

    @Test
    void an_added_bill_can_end_too() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "A short course");
        change(
                owner,
                scenario,
                "ADD",
                "BILL",
                null,
                "{\"name\":\"Course\",\"expectedAmount\":\"80.00\",\"schedule\":"
                        + MONTHLY_15
                        + ",\"endDate\":\"%s\"}".formatted(now().plusMonths(1).atEndOfMonth()));

        assertThat(difference(owner, scenario, now().plusMonths(1))).isEqualTo("-80.0000");
        assertThat(difference(owner, scenario, now().plusMonths(2))).isEqualTo("0.0000");
    }

    @Test
    void a_date_without_an_amount_and_an_end_before_the_start_are_refused() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Refused");

        ApiResponse dateAlone =
                addChange(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"effectiveFrom\":\"%s-01\"}".formatted(now().plusMonths(1)));
        assertThat(dateAlone.status()).isEqualTo(400);
        assertThat(dateAlone.body()).contains("payload");

        ApiResponse backwards =
                addChange(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"startDate\":\"%s-01\",\"endDate\":\"%s-28\"}"
                                .formatted(now().plusMonths(3), now().plusMonths(2)));
        assertThat(backwards.status()).isEqualTo(400);
    }

    @Test
    void applying_writes_the_dated_row_and_the_end_date_to_the_real_bill() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up, phone stops");
        YearMonth from = now().plusMonths(3);
        UUID rentChange =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1000.00\",\"effectiveFrom\":\"%s-01\"}"
                                .formatted(from));
        UUID phoneChange =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.phone(),
                        "{\"endDate\":\"%s\"}".formatted(from.atEndOfMonth()));
        String scenarioLeft =
                comparison(owner, scenario, from.plusMonths(1))
                        .get("scenario")
                        .get("left")
                        .asString();

        ok(apply(owner, scenario, rentChange, billVersion(owner, plan.rent())));
        ok(apply(owner, scenario, phoneChange, billVersion(owner, plan.phone())));

        JsonNode terms = ok(owner.get("/api/bills/" + plan.rent() + "/terms"));
        assertThat(terms).hasSize(2);
        assertThat(terms.get(1).get("effectiveFrom").asString()).isEqualTo(from + "-01");
        assertThat(terms.get(1).get("expectedAmount").asString()).isEqualTo("1000.0000");
        assertThat(
                        ok(owner.get(
                                        "/api/bills/"
                                                + plan.rent()
                                                + "?period="
                                                + from.minusMonths(1)))
                                .get("occurrences")
                                .get(0)
                                .get("expectedAmount")
                                .asString())
                .as("the month before the date keeps the old amount")
                .isEqualTo("900.0000");
        assertThat(
                        ok(owner.get("/api/bills/" + plan.phone() + "?period=" + from))
                                .get("endDate")
                                .asString())
                .isEqualTo(from.atEndOfMonth().toString());
        JsonNode after = comparison(owner, scenario, from.plusMonths(1));
        assertThat(after.get("real").get("left").asString())
                .as("the real plan moved to meet the scenario")
                .isEqualTo(scenarioLeft);
        assertThat(after.get("difference").get("left").asString()).isEqualTo("0.0000");
    }

    /** CLAUDE.md #11: a phone that predates dated bill changes replaces the whole payload. */
    @Test
    void an_older_phone_replacing_a_dated_change_keeps_its_dates_and_only_a_null_clears_them() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up, then stops");
        YearMonth from = now().plusMonths(3);
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1000.00\",\"effectiveFrom\":\"%s-01\",\"endDate\":\"%s\"}"
                                .formatted(from, from.plusMonths(2).atEndOfMonth()));

        // The whole form as an older phone sends it: the amount, a new name, no dates.
        ApiResponse replaced =
                owner.patch(
                        "/api/scenarios/" + scenario + "/changes/" + change,
                        "{\"payload\":{\"name\":\"Flat\",\"expectedAmount\":\"1050.00\"}}");
        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        JsonNode payload = changePayload(owner, scenario, change);
        assertThat(payload.get("expectedAmount").asString()).isEqualTo("1050.00");
        assertThat(payload.get("effectiveFrom").asString()).isEqualTo(from + "-01");
        assertThat(payload.get("endDate").asString())
                .isEqualTo(from.plusMonths(2).atEndOfMonth().toString());
        assertThat(difference(owner, scenario, from.minusMonths(1)))
                .as("the months before the date still keep their amount")
                .isEqualTo("0.0000");
        assertThat(difference(owner, scenario, from)).isEqualTo("-150.0000");

        // An explicit null is the only way to clear one.
        ApiResponse cleared =
                owner.patch(
                        "/api/scenarios/" + scenario + "/changes/" + change,
                        "{\"payload\":{\"expectedAmount\":\"1050.00\",\"endDate\":null}}");
        assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
        JsonNode after = changePayload(owner, scenario, change);
        assertThat(after.get("effectiveFrom").asString()).isEqualTo(from + "-01");
        assertThat(after.get("endDate") == null || after.get("endDate").isNull()).isTrue();
    }

    /** The planner's debt term follows the real rule: a bill that ends carries nothing after it. */
    @Test
    void ending_a_bill_that_pays_a_debt_counts_the_debts_minimum_on_its_own_after_the_end() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Car payment by hand");
        YearMonth last = now().plusMonths(2);
        change(
                owner,
                scenario,
                "EDIT",
                "BILL",
                plan.carPayment(),
                "{\"endDate\":\"%s\"}".formatted(last.atEndOfMonth()));

        JsonNode after = comparison(owner, scenario, last.plusMonths(1));
        assertThat(after.get("difference").get("billsExcludingDebts").asString())
                .isEqualTo("0.0000");
        assertThat(after.get("scenario").get("debtPayments").asString())
                .as("the loan's minimum is still paid, now on its own")
                .isEqualTo(after.get("real").get("debtPayments").asString());
        assertThat(after.get("difference").get("left").asString()).isEqualTo("0.0000");
    }

    @Test
    void a_viewer_cannot_make_a_dated_bill_change() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Viewer");

        ApiResponse refused =
                addChange(
                        household.viewer(),
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.phone(),
                        "{\"endDate\":\"%s\"}".formatted(now().plusMonths(1).atEndOfMonth()));

        assertThat(refused.status()).isEqualTo(403);
    }

    // ------------------------------------------------------------------------------- internals

    private String difference(ApiClient client, UUID scenario, YearMonth month) {
        return comparison(client, scenario, month).get("difference").get("left").asString();
    }

    private static ApiResponse apply(ApiClient client, UUID scenario, UUID change, long version) {
        return client.post(
                "/api/scenarios/" + scenario + "/changes/" + change + "/apply",
                "{\"targetVersion\":%d}".formatted(version));
    }

    private static long billVersion(ApiClient client, UUID bill) {
        return ok(client.get("/api/bills/" + bill + "?period=" + now())).get("version").asLong();
    }

    private static JsonNode changePayload(ApiClient client, UUID scenario, UUID change) {
        for (JsonNode one : ok(client.get("/api/scenarios/" + scenario)).get("changes")) {
            if (change.toString().equals(one.get("id").asString())) {
                return one.get("payload");
            }
        }
        throw new AssertionError("no change " + change);
    }

    private static JsonNode line(JsonNode lines, String name) {
        for (JsonNode line : lines) {
            if (name.equals(line.get("name").asString())) {
                return line;
            }
        }
        throw new AssertionError("no line named " + name + " in " + lines);
    }
}
