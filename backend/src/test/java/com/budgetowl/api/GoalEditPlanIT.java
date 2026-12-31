package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The goal edit sets the monthly plan too (#211): {@code PATCH /api/goals/{id}} with an optional
 * {@code monthlyContribution} and {@code fromPeriod}, in one transaction under the goal's one
 * {@code version}, exactly as {@code PUT /contribution-plan/{fromPeriod}} does. Without them the
 * edit is what it always was, which is what a phone a release behind sends.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GoalEditPlanIT extends ApiTestBase {

    private static YearMonth now() {
        return YearMonth.now(ZoneOffset.UTC);
    }

    @Test
    void an_edit_with_a_monthly_contribution_sets_the_plan_from_the_current_month() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");

        ApiResponse edited =
                patch(
                        household.owner(),
                        goal,
                        "\"name\":\"Kyoto\",\"monthlyContribution\":\"165.00\"");

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("name")).isEqualTo("Kyoto");
        assertThat(edited.stringField("monthlyContribution")).isEqualTo("165.0000");
        assertThat(edited.stringField("planned")).isEqualTo("165.0000");
        ApiResponse plan = household.owner().get("/api/goals/" + goal + "/contribution-plan");
        // The create's step was this month too, so it is replaced, not joined.
        assertThat(plan.numberField("totalElements")).isEqualTo(1L);
        assertThat(plan.stringField("fromPeriod")).isEqualTo(now().toString());
        assertThat(plan.stringField("monthlyAmount")).isEqualTo("165.0000");
        assertThat(household.owner().get("/api/goals/" + goal).numberField("version"))
                .isEqualTo(edited.numberField("version"));
    }

    @Test
    void a_plan_a_rename_and_an_account_in_one_patch_move_the_version_exactly_once() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        UUID account = createAccount(household.owner(), "Holiday savings", null);
        long before = version(household.owner(), goal);

        ApiResponse edited =
                patch(
                        household.owner(),
                        goal,
                        "\"name\":\"Kyoto\",\"accountId\":\"%s\",\"monthlyContribution\":\"165\""
                                .formatted(account));

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("name")).isEqualTo("Kyoto");
        assertThat(edited.stringField("accountId")).isEqualTo(account.toString());
        assertThat(edited.stringField("monthlyContribution")).isEqualTo("165.0000");
        assertThat(edited.numberField("version"))
                .as("one write: the plan and the fields are saved together, not one after another")
                .isEqualTo(before + 1);
    }

    @Test
    void a_name_taken_with_a_plan_change_is_refused_and_saves_neither() {
        Household household = seedHousehold();
        japan(household.owner(), "50");
        UUID goal =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/goals",
                                        "{\"name\":\"Kyoto\",\"targetAmount\":\"2000\","
                                                + "\"monthlyContribution\":\"110\"}")
                                .stringField("id"));
        long before = version(household.owner(), goal);
        Long steps =
                jdbc.queryForObject("SELECT count(*) FROM goal_contribution_steps", Long.class);

        // The plan's steps are written and flushed first; the name index refuses afterwards.
        ApiResponse refused =
                patch(
                        household.owner(),
                        goal,
                        "\"name\":\"Japan\",\"monthlyContribution\":\"165\",\"fromPeriod\":\"%s\""
                                .formatted(now().plusMonths(1)));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("goal-name-taken");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goal_contribution_steps", Long.class))
                .as("the step written before the refusal is rolled back")
                .isEqualTo(steps);
        ApiResponse read = household.owner().get("/api/goals/" + goal);
        assertThat(read.numberField("version")).isEqualTo(before);
        assertThat(read.stringField("name")).isEqualTo("Kyoto");
        assertThat(read.stringField("monthlyContribution")).isEqualTo("110.0000");
    }

    @Test
    void a_from_period_ahead_leaves_this_month_alone_and_adds_a_later_step() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        YearMonth september = now().plusMonths(2);

        ApiResponse edited =
                patch(
                        household.owner(),
                        goal,
                        "\"monthlyContribution\":\"165\",\"fromPeriod\":\"%s\""
                                .formatted(september));

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("monthlyContribution")).isEqualTo("110.0000");
        ApiResponse plan = household.owner().get("/api/goals/" + goal + "/contribution-plan");
        assertThat(plan.numberField("totalElements")).isEqualTo(2L);
        assertThat(plan.body())
                .contains(
                        "\"fromPeriod\":\"" + now() + "\"",
                        "\"fromPeriod\":\"" + september + "\"",
                        "\"monthlyAmount\":\"165.0000\"");
    }

    @Test
    void a_past_month_is_refused_and_neither_the_plan_nor_the_goal_is_saved() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        long before = version(household.owner(), goal);

        ApiResponse refused =
                patch(
                        household.owner(),
                        goal,
                        "\"name\":\"Kyoto\",\"monthlyContribution\":\"165\",\"fromPeriod\":\"%s\""
                                .formatted(now().minusMonths(1)));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("goal-plan-period-past");
        ApiResponse read = household.owner().get("/api/goals/" + goal);
        assertThat(read.stringField("name")).isEqualTo("Japan");
        assertThat(read.stringField("monthlyContribution")).isEqualTo("110.0000");
        assertThat(read.numberField("version")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goal_contribution_steps", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_refusal_of_the_goal_fields_saves_no_plan_either() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");

        ApiResponse refused =
                patch(
                        household.owner(),
                        goal,
                        "\"targetAmount\":\"0\",\"monthlyContribution\":\"165\"");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(household.owner().get("/api/goals/" + goal).stringField("monthlyContribution"))
                .as("one transaction: the plan written before the refusal is rolled back")
                .isEqualTo("110.0000");
    }

    @Test
    void an_edit_without_one_leaves_the_plan_exactly_as_it_was() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        household
                .owner()
                .put(
                        "/api/goals/" + goal + "/contribution-plan/" + now().plusMonths(3),
                        "{\"monthlyAmount\":\"200\",\"version\":%d}"
                                .formatted(version(household.owner(), goal)));
        String plan = household.owner().get("/api/goals/" + goal + "/contribution-plan").body();

        ApiResponse edited = patch(household.owner(), goal, "\"name\":\"Kyoto\"");

        assertThat(edited.status()).isEqualTo(200);
        assertThat(household.owner().get("/api/goals/" + goal + "/contribution-plan").body())
                .isEqualTo(plan);
    }

    @Test
    void the_same_amount_again_writes_nothing_and_keeps_the_version() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        long before = version(household.owner(), goal);

        ApiResponse same = patch(household.owner(), goal, "\"monthlyContribution\":\"110.00\"");

        assertThat(same.status()).isEqualTo(200);
        assertThat(same.numberField("version")).isEqualTo(before);
    }

    @Test
    void a_stale_version_is_refused_and_changes_nothing() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        long stale = version(household.owner(), goal);
        patch(household.owner(), goal, "\"monthlyContribution\":\"120\"");

        ApiResponse refused =
                household
                        .member()
                        .patch(
                                "/api/goals/" + goal,
                                "{\"monthlyContribution\":\"165\",\"version\":%d}"
                                        .formatted(stale));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("stale-version");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("monthlyContribution"))
                .isEqualTo("120.0000");
    }

    @Test
    void the_plan_set_by_an_edit_moves_the_version_the_plan_endpoint_checks() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        long before = version(household.owner(), goal);

        patch(household.owner(), goal, "\"monthlyContribution\":\"120\"");
        ApiResponse stale =
                household
                        .member()
                        .put(
                                "/api/goals/" + goal + "/contribution-plan/" + now(),
                                "{\"monthlyAmount\":\"130\",\"version\":%d}".formatted(before));

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void a_viewer_may_not_set_the_plan_through_an_edit() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");

        ApiResponse refused = patch(household.viewer(), goal, "\"monthlyContribution\":\"165\"");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("read-only-role");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("monthlyContribution"))
                .isEqualTo("110.0000");
    }

    @Test
    void an_archived_goal_takes_no_plan_through_an_edit_but_still_takes_a_rename() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        household.owner().post("/api/goals/" + goal + "/archive", null);

        ApiResponse plan = patch(household.owner(), goal, "\"monthlyContribution\":\"165\"");
        ApiResponse rename = patch(household.owner(), goal, "\"name\":\"Kyoto\"");

        assertThat(plan.status()).isEqualTo(409);
        assertThat(plan.stringField("code")).isEqualTo("goal-archived");
        assertThat(rename.status()).isEqualTo(200);
    }

    @Test
    void invalid_plan_fields_are_a_400_naming_the_field_and_save_nothing() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        UUID yen =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/goals",
                                        "{\"name\":\"Tokyo\",\"targetAmount\":\"350000\","
                                                + "\"currency\":\"JPY\"}")
                                .stringField("id"));

        ApiResponse malformed = patch(household.owner(), goal, "\"monthlyContribution\":\"ten\"");
        ApiResponse negative = patch(household.owner(), goal, "\"monthlyContribution\":\"-5\"");
        ApiResponse numeric = patch(household.owner(), goal, "\"monthlyContribution\":165");
        ApiResponse tooPrecise =
                patch(household.owner(), goal, "\"monthlyContribution\":\"1.00001\"");
        ApiResponse yenPence = patch(household.owner(), yen, "\"monthlyContribution\":\"100.5\"");
        ApiResponse monthAlone =
                patch(household.owner(), goal, "\"fromPeriod\":\"%s\"".formatted(now()));
        ApiResponse badMonth =
                patch(
                        household.owner(),
                        goal,
                        "\"monthlyContribution\":\"165\",\"fromPeriod\":\"not-a-month\"");
        ApiResponse tooFar =
                patch(
                        household.owner(),
                        goal,
                        "\"monthlyContribution\":\"165\",\"fromPeriod\":\"%s\""
                                .formatted(now().plusMonths(25)));

        assertThat(malformed.status()).isEqualTo(400);
        assertThat(malformed.body())
                .contains("\"field\":\"monthlyContribution\"")
                .doesNotContain("ten");
        assertThat(negative.status()).isEqualTo(400);
        assertThat(numeric.status()).as("amounts are strings (ADR-0006)").isEqualTo(400);
        assertThat(tooPrecise.status()).isEqualTo(400);
        assertThat(yenPence.status()).isEqualTo(400);
        assertThat(yenPence.body()).contains("\"field\":\"monthlyContribution\"");
        assertThat(monthAlone.status()).isEqualTo(400);
        assertThat(monthAlone.body()).contains("\"field\":\"fromPeriod\"");
        assertThat(badMonth.status()).isEqualTo(400);
        assertThat(tooFar.status()).isEqualTo(422);
        assertThat(tooFar.stringField("code")).isEqualTo("goal-plan-period-too-far");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("monthlyContribution"))
                .isEqualTo("110.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goal_contribution_steps", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void the_bearer_transport_sets_the_plan_identically() {
        Household household = seedHousehold();
        UUID goal = japan(household.owner(), "110");
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        ApiResponse edited = patch(phone, goal, "\"monthlyContribution\":\"165\"");

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("monthlyContribution")).isEqualTo("165.0000");
    }

    // ------------------------------------------------------------------------------ helpers

    private static UUID japan(ApiClient client, String monthly) {
        ApiResponse created =
                client.post(
                        "/api/goals",
                        "{\"name\":\"Japan\",\"targetAmount\":\"3500\",\"monthlyContribution\":\"%s\"}"
                                .formatted(monthly));
        if (created.status() != 201) {
            throw new AssertionError("could not create a goal: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    /** A PATCH of these fields at the goal's current version. */
    private static ApiResponse patch(ApiClient client, UUID goal, String fields) {
        return client.patch(
                "/api/goals/" + goal,
                "{%s,\"version\":%d}".formatted(fields, version(client, goal)));
    }

    private static long version(ApiClient client, UUID goal) {
        return client.get("/api/goals/" + goal).numberField("version");
    }
}
