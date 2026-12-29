package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Scenario data never reaches the real plan (#54): not What's left, not the check-in, not Home, not
 * the reports, not an import — and nothing the planner reads writes a row, which is what proves it
 * never calls the envelope fill that the live summary endpoint does.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlannerIsolationIT extends PlannerTestBase {

    /** Tables the planner owns, and tables that change because somebody is signed in. */
    private static final String NOT_THE_PLAN =
            "('scenarios','scenario_changes','flyway_schema_history','spring_session',"
                    + "'spring_session_attributes','auth_tokens',"
                    // The server's own log (ADR-0090): it records the requests themselves.
                    + "'app_logs')";

    @Test
    void a_scenario_holding_every_kind_of_change_leaves_every_live_response_byte_equal() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID side = created(owner.post("/api/income", income("Side", "100.00")), "income");
        UUID misc = envelope(owner, "Misc", now().toString(), "50.00");
        List<String> stable = liveReads(owner);
        assertThat(liveReads(owner)).as("the reads are stable on their own").isEqualTo(stable);

        everyKindOfChange(owner, plan, side, misc);

        assertThat(liveReads(owner)).isEqualTo(stable);
    }

    @Test
    void reading_and_changing_scenarios_writes_no_row_of_the_real_plan_and_no_envelope_copy() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID side = created(owner.post("/api/income", income("Side", "100.00")), "income");
        UUID misc = envelope(owner, "Misc", now().toString(), "50.00");
        // A repeating envelope: the live summary copies it into later months, and the planner must
        // count those copies without writing them.
        assertThat(
                        owner.post(
                                        "/api/envelopes",
                                        "{\"name\":\"Water\",\"period\":\"%s\",\"amount\":\"25.00\",\"repeats\":true}"
                                                .formatted(now()))
                                .status())
                .isEqualTo(201);
        Map<String, String> before = tableHashes();

        everyKindOfChange(owner, plan, side, misc);

        assertThat(tableHashes()).isEqualTo(before);
    }

    @Test
    void the_scenario_column_counts_a_repeating_envelope_in_a_later_month_as_the_real_plan_does() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        assertThat(
                        owner.post(
                                        "/api/envelopes",
                                        "{\"name\":\"Water\",\"period\":\"%s\",\"amount\":\"25.00\",\"repeats\":true}"
                                                .formatted(now()))
                                .status())
                .isEqualTo(201);
        UUID scenario = scenario(owner, "Nothing changed");

        var compared = comparison(owner, scenario, now().plusMonths(1));
        var live = summary(owner, now().plusMonths(1));

        assertThat(compared.get("scenario").get("envelopesAllocated").asString())
                .isEqualTo(live.get("envelopesAllocated").asString());
    }

    private void everyKindOfChange(ApiClient owner, Plan plan, UUID side, UUID misc) {
        UUID scenario = scenario(owner, "Everything");
        change(owner, scenario, "EDIT", "BILL", plan.rent(), "{\"expectedAmount\":\"1500.00\"}");
        change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");
        UUID gym =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + "}");
        change(owner, scenario, "EDIT", "INCOME", plan.salary(), "{\"amount\":\"3000.00\"}");
        change(
                owner,
                scenario,
                "REMOVE",
                "INCOME",
                side,
                "{\"endDate\":\"%s-28\"}".formatted(now()));
        change(
                owner,
                scenario,
                "ADD",
                "INCOME",
                null,
                "{\"name\":\"Gig\",\"amount\":\"200.00\",\"schedule\":" + MONTHLY_1 + "}");
        change(owner, scenario, "EDIT", "ENVELOPE", plan.groceries(), "{\"amount\":\"900.00\"}");
        change(owner, scenario, "REMOVE", "ENVELOPE", misc, "{}");
        change(
                owner,
                scenario,
                "ADD",
                "ENVELOPE",
                null,
                "{\"name\":\"Holiday\",\"month\":\"%s\",\"amount\":\"250.00\"}"
                        .formatted(now().plusMonths(1)));
        change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"300.00\"}");
        // A goal's plan from next month (#136): the live goal and its plan steps stay as they are
        // until apply, which this test never calls.
        UUID japan =
                UUID.fromString(
                        ok(owner.get("/api/goals")).get("content").get(0).get("id").asString());
        change(
                owner,
                scenario,
                "EDIT",
                "GOAL",
                japan,
                "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"0\"}".formatted(now().plusMonths(1)));

        for (int ahead = 0; ahead <= 4; ahead++) {
            comparison(owner, scenario, now().plusMonths(ahead));
        }
        ok(owner.get("/api/scenarios"));
        ok(owner.get("/api/scenarios/" + scenario));
        UUID copy =
                created(
                        owner.post(
                                "/api/scenarios",
                                "{\"name\":\"Copy\",\"copyOf\":\"" + scenario + "\"}"),
                        "a copy");
        comparison(owner, copy, now().plusMonths(2));
        assertThat(owner.delete("/api/scenarios/" + scenario + "/changes/" + gym).status())
                .isEqualTo(204);
        assertThat(owner.delete("/api/scenarios/" + copy).status()).isEqualTo(204);
    }

    /** Every live read the planner could disturb, as response bodies. */
    private List<String> liveReads(ApiClient client) {
        List<String> reads = new ArrayList<>();
        for (int ahead = 0; ahead <= 4; ahead++) {
            reads.add(client.get("/api/periods/" + now().plusMonths(ahead) + "/summary").body());
        }
        for (String path :
                new String[] {
                    "/api/debt-plan",
                    "/api/debts",
                    "/api/bills?period=" + now(),
                    "/api/income?period=" + now(),
                    "/api/envelopes?period=" + now(),
                    "/api/goals",
                    "/api/net-worth",
                    "/api/check-ins/current",
                    "/api/reports/income-and-spending?from=" + now().minusMonths(1) + "&to=" + now()
                }) {
            ApiResponse response = client.get(path);
            assertThat(response.status()).as(path).isEqualTo(200);
            reads.add(response.bodyWithoutCorrelationId());
        }
        // Each goal's plan steps: a goal change in a scenario is not a plan step until applied.
        for (var goal : ok(client.get("/api/goals")).get("content")) {
            reads.add(
                    client.get("/api/goals/" + goal.get("id").asString() + "/contribution-plan")
                            .bodyWithoutCorrelationId());
        }
        return reads;
    }

    /** One hash per table of the real plan: its rows, as text, in a fixed order. */
    private Map<String, String> tableHashes() {
        Map<String, String> hashes = new LinkedHashMap<>();
        List<String> tables =
                jdbc.queryForList(
                        "SELECT table_name FROM information_schema.tables"
                                + " WHERE table_schema = 'public' AND table_type = 'BASE TABLE'"
                                + " AND table_name NOT IN "
                                + NOT_THE_PLAN
                                + " ORDER BY table_name",
                        String.class);
        for (String table : tables) {
            hashes.put(
                    table,
                    jdbc.queryForObject(
                            "SELECT md5(coalesce(string_agg(t::text, '|' ORDER BY t::text), ''))"
                                    + " FROM \"%s\" t".formatted(table),
                            String.class));
        }
        assertThat(hashes).containsKeys("bills", "envelopes", "income_sources", "debts");
        return hashes;
    }

    private static String income(String name, String amount) {
        return "{\"name\":\"%s\",\"amount\":\"%s\",\"schedule\":%s}"
                .formatted(name, amount, MONTHLY_1);
    }
}
