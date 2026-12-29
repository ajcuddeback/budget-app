package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * #136: a scenario can change a goal's monthly set-aside from a month on, or pause it (zero). The
 * goal's plan in the scenario is the live plan with the change applied exactly as {@code PUT
 * /api/goals/{id}/contribution-plan/{fromPeriod}} applies it; the real side never moves, and the
 * planner writes nothing live until apply. Money here is planning only: nothing moves an account
 * (CLAUDE.md #13), and the line says so on screen.
 *
 * <p>Figures from the demo plan ({@link PlannerTestBase#seedPlan}): the Japan goal plans 110 a
 * month from this month, against a target of 3,500, so it counts 110 in every month compared.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioGoalChangeIT extends PlannerTestBase {

    private static YearMonth next() {
        return now().plusMonths(1);
    }

    @Test
    void a_new_amount_from_next_month_moves_the_set_aside_and_left_in_those_months_only() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Save more");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200.00"));

        JsonNode thisMonth = comparison(owner, scenario, now());
        assertThat(thisMonth.get("scenario").get("goalsSetAside").asString()).isEqualTo("110.0000");
        assertThat(thisMonth.get("difference").get("goalsSetAside").asString()).isEqualTo("0.0000");
        assertThat(thisMonth.get("difference").get("left").asString()).isEqualTo("0.0000");

        for (YearMonth month :
                new YearMonth[] {next(), now().plusMonths(3), now().plusMonths(12)}) {
            JsonNode compared = comparison(owner, scenario, month);
            assertThat(compared.get("real").get("goalsSetAside").asString()).isEqualTo("110.0000");
            assertThat(compared.get("scenario").get("goalsSetAside").asString())
                    .isEqualTo("200.0000");
            assertThat(compared.get("difference").get("goalsSetAside").asString())
                    .isEqualTo("90.0000");
            assertThat(compared.get("difference").get("committed").asString()).isEqualTo("90.0000");
            assertThat(compared.get("difference").get("left").asString()).isEqualTo("-90.0000");
            // Nothing else about the month moved.
            assertThat(compared.get("difference").get("income").asString()).isEqualTo("0.0000");
            assertThat(compared.get("difference").get("billsExcludingDebts").asString())
                    .isEqualTo("0.0000");
        }
    }

    @Test
    void a_lower_amount_frees_money_in_the_scenario() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Save less");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "50.00"));

        JsonNode compared = comparison(owner, scenario, next());

        assertThat(compared.get("scenario").get("goalsSetAside").asString()).isEqualTo("50.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("60.0000");
    }

    @Test
    void pausing_a_goal_is_zero_from_that_month_and_the_line_says_paused_from_then() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Pause Japan");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(now().plusMonths(2), "0"));

        JsonNode before = comparison(owner, scenario, next());
        assertThat(before.get("scenario").get("goalsSetAside").asString()).isEqualTo("110.0000");
        JsonNode beforeLine = line(before.get("goals"), "Japan");
        assertThat(beforeLine.get("mark").asString()).isEqualTo("EDITED");
        assertThat(beforeLine.get("pausedFrom").isNull()).isTrue();

        for (YearMonth month : new YearMonth[] {now().plusMonths(2), now().plusMonths(9)}) {
            JsonNode compared = comparison(owner, scenario, month);
            assertThat(compared.get("scenario").get("goalsSetAside").asString())
                    .isEqualTo("0.0000");
            assertThat(compared.get("real").get("goalsSetAside").asString()).isEqualTo("110.0000");
            assertThat(compared.get("difference").get("left").asString()).isEqualTo("110.0000");
            JsonNode line = line(compared.get("goals"), "Japan");
            assertThat(line.get("real").asString()).isEqualTo("110.0000");
            assertThat(line.get("scenario").asString()).isEqualTo("0.0000");
            assertThat(line.get("pausedFrom").asString()).isEqualTo(now().plusMonths(2).toString());
        }
    }

    @Test
    void every_unarchived_goal_has_a_line_and_only_the_changed_one_is_marked() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        created(
                owner.post(
                        "/api/goals",
                        "{\"name\":\"Roof\",\"targetAmount\":\"9000\",\"monthlyContribution\":\"75\"}"),
                "a goal");
        UUID old =
                created(
                        owner.post("/api/goals", "{\"name\":\"Old\",\"targetAmount\":\"10\"}"),
                        "g");
        assertThat(owner.post("/api/goals/" + old + "/archive", "{}").status()).isEqualTo(200);
        UUID scenario = scenario(owner, "Japan only");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200.00"));

        JsonNode goals = comparison(owner, scenario, next()).get("goals");

        assertThat(goals).hasSize(2);
        JsonNode roof = line(goals, "Roof");
        assertThat(roof.get("real").asString()).isEqualTo("75.0000");
        assertThat(roof.get("scenario").asString()).isEqualTo("75.0000");
        assertThat(roof.get("mark").isNull()).isTrue();
        assertThat(line(goals, "Japan").get("mark").asString()).isEqualTo("EDITED");
    }

    @Test
    void the_new_amount_replaces_later_steps_as_the_real_plan_write_does() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        assertThat(setPlan(owner, japan, now().plusMonths(3), "300.00").status()).isEqualTo(200);
        UUID scenario = scenario(owner, "From next month");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "50.00"));

        JsonNode later = comparison(owner, scenario, now().plusMonths(4));

        // Real follows its own step of 300 from month 3; the scenario's step replaces it.
        assertThat(later.get("real").get("goalsSetAside").asString()).isEqualTo("300.0000");
        assertThat(later.get("scenario").get("goalsSetAside").asString()).isEqualTo("50.0000");
    }

    @Test
    void the_real_side_and_every_live_figure_stay_as_they_were() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        String stepsBefore = owner.get("/api/goals/" + japan + "/contribution-plan").body();
        String goalBefore = owner.get("/api/goals/" + japan).bodyWithoutCorrelationId();
        String summaryBefore = summary(owner, next()).toString();
        UUID scenario = scenario(owner, "Look, don't touch");
        change(owner, scenario, "EDIT", "GOAL", japan, edit(now(), "0"));

        JsonNode compared = comparison(owner, scenario, next());

        for (String figure : FIGURES) {
            assertThat(compared.get("real").get(figure).asString())
                    .as(figure)
                    .isEqualTo(summary(owner, next()).get(figure).asString());
        }
        assertThat(owner.get("/api/goals/" + japan + "/contribution-plan").body())
                .isEqualTo(stepsBefore);
        assertThat(owner.get("/api/goals/" + japan).bodyWithoutCorrelationId())
                .isEqualTo(goalBefore);
        assertThat(summary(owner, next()).toString()).isEqualTo(summaryBefore);
    }

    // ------------------------------------------------------------------------------ refusals

    @Test
    void adding_or_removing_a_goal_is_refused() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Not offered");

        ApiResponse add =
                addChange(
                        owner,
                        scenario,
                        "ADD",
                        "GOAL",
                        null,
                        "{\"name\":\"Boat\",\"fromPeriod\":\"%s\",\"monthlyAmount\":\"10\"}"
                                .formatted(next()));
        ApiResponse remove = addChange(owner, scenario, "REMOVE", "GOAL", japan, "{}");

        assertThat(add.status()).isEqualTo(400);
        assertThat(add.body()).contains("validation-failed").contains("kind");
        assertThat(remove.status()).isEqualTo(400);
        assertThat(remove.body()).contains("validation-failed").contains("kind");
        assertThat(ok(owner.get("/api/scenarios/" + scenario)).get("changeCount").asInt()).isZero();
    }

    @Test
    void a_malformed_payload_is_refused() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Bad");
        for (String payload :
                new String[] {
                    "{}",
                    "{\"fromPeriod\":\"%s\"}".formatted(next()),
                    "{\"monthlyAmount\":\"10.00\"}",
                    // An amount is a string, never a number (ADR-0006).
                    "{\"fromPeriod\":\"%s\",\"monthlyAmount\":10}".formatted(next()),
                    "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"-5\"}".formatted(next()),
                    // A dollar has two decimal places; the real write refuses a third.
                    "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"10.005\"}".formatted(next()),
                    "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"1000000000000000000\"}"
                            .formatted(next()),
                    "{\"fromPeriod\":\"%s-01\",\"monthlyAmount\":\"10\"}".formatted(next()),
                    "{\"fromPeriod\":\"soon\",\"monthlyAmount\":\"10\"}",
                    // Parses, and no client can read it back: outside the live calendar range.
                    "{\"fromPeriod\":\"+10000-01\",\"monthlyAmount\":\"10\"}",
                    "{\"fromPeriod\":\"-0001-01\",\"monthlyAmount\":\"10\"}",
                    "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"10\",\"extra\":1}".formatted(next())
                }) {
            ApiResponse refused = addChange(owner, scenario, "EDIT", "GOAL", japan, payload);
            assertThat(refused.status()).as(payload).isEqualTo(400);
            assertThat(refused.body()).as(payload).contains("validation-failed");
        }
        assertThat(ok(owner.get("/api/scenarios/" + scenario)).get("changeCount").asInt()).isZero();
    }

    @Test
    void a_second_change_to_one_goal_is_refused_naming_the_first() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Once");
        UUID first = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200"));

        ApiResponse second = addChange(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "10"));

        assertThat(second.status()).isEqualTo(409);
        assertThat(second.body()).contains("scenario-change-exists").contains(first.toString());
    }

    @Test
    void a_goal_that_is_not_the_households_is_a_404() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Nobody's goal");

        // One household per instance (ADR-0026), so another household's goal is an id that
        // resolves to nothing here, exactly as the planner's other targets are tested.
        ApiResponse refused =
                addChange(owner, scenario, "EDIT", "GOAL", UUID.randomUUID(), edit(next(), "10"));

        assertThat(refused.status()).isEqualTo(404);
        // An id of another kind in this household is not a goal either.
        ApiResponse billId =
                addChange(owner, scenario, "EDIT", "GOAL", plan.rent(), edit(next(), "10"));
        assertThat(billId.status()).isEqualTo(404);
        assertThat(ok(owner.get("/api/scenarios/" + scenario)).get("changeCount").asInt()).isZero();
    }

    @Test
    void a_viewer_reads_the_goal_lines_and_cannot_change_or_apply() {
        Household household = seedHousehold();
        seedPlan(household.owner());
        UUID japan = goal(household.owner(), "Japan");
        UUID scenario = scenario(household.owner(), "Look");
        UUID change =
                change(household.owner(), scenario, "EDIT", "GOAL", japan, edit(next(), "200"));
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "viewer phone");

        assertThat(
                        comparison(household.viewer(), scenario, next())
                                .get("goals")
                                .get(0)
                                .get("name")
                                .asString())
                .isEqualTo("Japan");
        assertThat(
                        addChange(
                                        household.viewer(),
                                        scenario,
                                        "EDIT",
                                        "GOAL",
                                        japan,
                                        edit(now().plusMonths(2), "1"))
                                .status())
                .isEqualTo(403);
        assertThat(
                        addChange(
                                        phone,
                                        scenario,
                                        "EDIT",
                                        "GOAL",
                                        japan,
                                        edit(now().plusMonths(2), "1"))
                                .status())
                .isEqualTo(403);
        long version = goalVersion(household.owner(), japan);
        assertThat(apply(household.viewer(), scenario, change, version).status()).isEqualTo(403);
        assertThat(apply(phone, scenario, change, version).status()).isEqualTo(403);

        assertThat(goalVersion(household.owner(), japan)).isEqualTo(version);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    // ----------------------------------------------------------------------------- apply back

    @Test
    void applying_writes_the_real_plan_step_and_the_live_set_aside_then_matches() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Do it");
        UUID change = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200.00"));
        String wanted =
                comparison(owner, scenario, now().plusMonths(3))
                        .get("scenario")
                        .get("goalsSetAside")
                        .asString();
        assertThat(summary(owner, next()).get("goalsSetAside").asString()).isEqualTo("110.0000");

        JsonNode applied = ok(apply(owner, scenario, change, goalVersion(owner, japan)));

        assertThat(applied.get("targetType").asString()).isEqualTo("GOAL");
        assertThat(applied.get("targetId").asString()).isEqualTo(japan.toString());
        assertThat(applied.get("scenario").get("changeCount").asInt()).isZero();
        JsonNode steps = ok(owner.get("/api/goals/" + japan + "/contribution-plan")).get("content");
        assertThat(steps).hasSize(2);
        assertThat(steps.get(1).get("fromPeriod").asString()).isEqualTo(next().toString());
        assertThat(steps.get(1).get("monthlyAmount").asString()).isEqualTo("200.0000");
        assertThat(summary(owner, now()).get("goalsSetAside").asString()).isEqualTo("110.0000");
        assertThat(summary(owner, next()).get("goalsSetAside").asString()).isEqualTo("200.0000");
        assertThat(summary(owner, now().plusMonths(3)).get("goalsSetAside").asString())
                .isEqualTo(wanted);
    }

    @Test
    void applying_a_pause_writes_a_zero_step() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Pause");
        UUID change = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "0"));

        ok(apply(owner, scenario, change, goalVersion(owner, japan)));

        assertThat(summary(owner, next()).get("goalsSetAside").asString()).isEqualTo("0.0000");
        assertThat(summary(owner, now()).get("goalsSetAside").asString()).isEqualTo("110.0000");
    }

    @Test
    void applying_from_a_month_already_past_is_the_live_goal_plan_period_past() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Last month");
        UUID change =
                change(owner, scenario, "EDIT", "GOAL", japan, edit(now().minusMonths(1), "500"));
        String stepsBefore = owner.get("/api/goals/" + japan + "/contribution-plan").body();

        ApiResponse refused = apply(owner, scenario, change, goalVersion(owner, japan));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body()).contains("goal-plan-period-past");
        assertThat(owner.get("/api/goals/" + japan + "/contribution-plan").body())
                .isEqualTo(stepsBefore);
        // The change stays, so the household can fix it.
        assertThat(ok(owner.get("/api/scenarios/" + scenario)).get("changeCount").asInt())
                .isEqualTo(1);
    }

    @Test
    void a_goal_that_changed_since_is_still_applied_but_a_stale_version_is_refused() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Stale");
        UUID change = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200"));
        long made = goalVersion(owner, japan);
        assertThat(setPlan(owner, japan, now().plusMonths(5), "90.00").status()).isEqualTo(200);

        JsonNode shown = ok(owner.get("/api/scenarios/" + scenario)).get("changes").get(0);
        assertThat(shown.get("status").asString()).isEqualTo("TARGET_CHANGED");
        // Still applied: the scenario's amount wins from its month.
        assertThat(
                        comparison(owner, scenario, next())
                                .get("scenario")
                                .get("goalsSetAside")
                                .asString())
                .isEqualTo("200.0000");
        ApiResponse stale = apply(owner, scenario, change, made);
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.body()).contains("stale-version");
        assertThat(apply(owner, scenario, change, null).status()).isEqualTo(400);

        ok(apply(owner, scenario, change, goalVersion(owner, japan)));
    }

    @Test
    void an_archived_goal_cannot_be_changed_and_a_change_to_one_that_gets_archived_is_stale() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID roof =
                created(
                        owner.post(
                                "/api/goals",
                                "{\"name\":\"Roof\",\"targetAmount\":\"9000\",\"monthlyContribution\":\"75\"}"),
                        "a goal");
        UUID scenario = scenario(owner, "Then archived");
        UUID change = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200"));
        assertThat(owner.post("/api/goals/" + japan + "/archive", "{}").status()).isEqualTo(200);

        JsonNode shown = ok(owner.get("/api/scenarios/" + scenario));
        assertThat(shown.get("needsLookCount").asInt()).isEqualTo(1);
        assertThat(shown.get("changes").get(0).get("status").asString()).isEqualTo("TARGET_GONE");
        JsonNode compared = comparison(owner, scenario, next());
        // The archived goal is out of the plan on both sides, and its change is a stale line.
        assertThat(compared.get("difference").get("goalsSetAside").asString()).isEqualTo("0.0000");
        assertThat(line(compared.get("goals"), "Japan").get("mark").asString()).isEqualTo("STALE");
        ApiResponse refused = apply(owner, scenario, change, 0L);
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body()).contains("scenario-change-not-applicable");
        // And a new change to an archived goal is the live goal-archived.
        ApiResponse again = addChange(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "5"));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body()).contains("goal-archived");
        // The goal that is still there is unaffected.
        assertThat(line(compared.get("goals"), "Roof").get("mark").isNull()).isTrue();
        assertThat(roof).isNotNull();
    }

    @Test
    void a_deleted_goal_leaves_a_stale_change() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID japan = goal(owner, "Japan");
        UUID scenario = scenario(owner, "Then deleted");
        UUID change = change(owner, scenario, "EDIT", "GOAL", japan, edit(next(), "200"));
        assertThat(owner.delete("/api/goals/" + japan).status()).isEqualTo(204);

        JsonNode compared = comparison(owner, scenario, next());

        assertThat(compared.get("changes").get(0).get("status").asString())
                .isEqualTo("TARGET_GONE");
        assertThat(line(compared.get("goals"), "Japan").get("mark").asString()).isEqualTo("STALE");
        assertThat(apply(owner, scenario, change, 0L).status()).isEqualTo(422);
    }

    // ---------------------------------------------------------------------------------- helpers

    private static String edit(YearMonth from, String amount) {
        return "{\"fromPeriod\":\"%s\",\"monthlyAmount\":\"%s\"}".formatted(from, amount);
    }

    private static UUID goal(ApiClient client, String name) {
        for (JsonNode goal : ok(client.get("/api/goals")).get("content")) {
            if (name.equals(goal.get("name").asString())) {
                return UUID.fromString(goal.get("id").asString());
            }
        }
        throw new AssertionError("no goal named " + name);
    }

    private static long goalVersion(ApiClient client, UUID goal) {
        return ok(client.get("/api/goals/" + goal)).get("version").asLong();
    }

    private static ApiResponse setPlan(ApiClient client, UUID goal, YearMonth from, String amount) {
        return client.put(
                "/api/goals/" + goal + "/contribution-plan/" + from,
                "{\"monthlyAmount\":\"%s\",\"version\":%d}"
                        .formatted(amount, goalVersion(client, goal)));
    }

    private static ApiResponse apply(ApiClient client, UUID scenario, UUID change, Long version) {
        return client.post(
                "/api/scenarios/" + scenario + "/changes/" + change + "/apply",
                version == null ? "{}" : "{\"targetVersion\":%d}".formatted(version));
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
