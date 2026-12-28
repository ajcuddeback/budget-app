package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.ConflictException;
import com.budgetowl.envelope.service.EnvelopeService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Apply-back (#54): one change at a time, through the real write, version-checked, and consumed in
 * the same transaction. One case per kind of change, then the refusals.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"ApplyService#apply"},
        writers = {com.budgetowl.planner.service.ApplyService.class})
class ApplyBackIT extends PlannerTestBase {

    @Autowired private EnvelopeService envelopeService;

    private static String next() {
        return now().plusMonths(1).toString();
    }

    @Test
    void editing_a_bill_changes_the_real_bill_and_consumes_the_change() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        String before =
                comparison(owner, scenario, now().plusMonths(1))
                        .get("scenario")
                        .get("left")
                        .asString();

        JsonNode applied = ok(apply(owner, scenario, change, billVersion(owner, plan.rent())));

        assertThat(applied.get("targetType").asString()).isEqualTo("BILL");
        assertThat(applied.get("targetId").asString()).isEqualTo(plan.rent().toString());
        assertThat(
                        ok(owner.get("/api/bills/" + plan.rent() + "?period=" + next()))
                                .get("expectedAmount")
                                .asString())
                .isEqualTo("1500.0000");
        assertThat(applied.get("scenario").get("changeCount").asInt()).isZero();
        JsonNode after = comparison(owner, scenario, now().plusMonths(1));
        assertThat(after.get("scenario").get("left").asString())
                .as("the scenario's own column is unchanged")
                .isEqualTo(before);
        assertThat(after.get("real").get("left").asString())
                .as("the real column moved to meet it")
                .isEqualTo(before);
        assertThat(after.get("difference").get("left").asString()).isEqualTo("0.0000");
    }

    @Test
    void the_real_result_is_what_calling_the_real_endpoint_with_the_same_payload_gives() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID twin = bill(owner, "Rent twin", "900.00", MONTHLY_1);
        UUID scenario = scenario(owner, "Rent up");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        long version = billVersion(owner, twin);
        assertThat(
                        owner.patch(
                                        "/api/bills/" + twin,
                                        "{\"expectedAmount\":\"1500.00\",\"version\":%d}"
                                                .formatted(version))
                                .status())
                .isEqualTo(200);

        ok(apply(owner, scenario, change, billVersion(owner, plan.rent())));

        JsonNode applied = ok(owner.get("/api/bills/" + plan.rent() + "?period=" + next()));
        JsonNode direct = ok(owner.get("/api/bills/" + twin + "?period=" + next()));
        for (String field :
                new String[] {"expectedAmount", "recurrence", "active", "amountVaries"}) {
            assertThat(applied.get(field)).as(field).isEqualTo(direct.get(field));
        }
        assertThat(applied.get("occurrences").get(0).get("expectedAmount"))
                .isEqualTo(direct.get("occurrences").get(0).get("expectedAmount"));
    }

    @Test
    void adding_a_bill_creates_it_for_real_and_removing_one_retires_it() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Gym, no phone");
        UUID add =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + "}");
        UUID remove = change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");

        JsonNode created = ok(apply(owner, scenario, add, null));
        ok(apply(owner, scenario, remove, billVersion(owner, plan.phone())));

        UUID gym = UUID.fromString(created.get("targetId").asString());
        assertThat(ok(owner.get("/api/bills/" + gym + "?period=" + next())).get("name").asString())
                .isEqualTo("Gym");
        assertThat(
                        ok(owner.get("/api/bills/" + plan.phone() + "?period=" + next()))
                                .get("active")
                                .asBoolean())
                .isFalse();
        assertThat(summary(owner, now().plusMonths(1)).get("left").asString())
                .isEqualTo("423.0000");
    }

    @Test
    void income_is_added_edited_from_a_date_and_retired() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID side =
                created(
                        owner.post(
                                "/api/income",
                                "{\"name\":\"Side\",\"amount\":\"100.00\",\"schedule\":"
                                        + MONTHLY_1
                                        + "}"),
                        "income");
        UUID scenario = scenario(owner, "Income");
        UUID add =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "INCOME",
                        null,
                        "{\"name\":\"Gig\",\"amount\":\"200.00\",\"schedule\":" + MONTHLY_1 + "}");
        UUID edit =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "INCOME",
                        plan.salary(),
                        "{\"amount\":\"3000.00\",\"effectiveFrom\":\"%s-01\"}"
                                .formatted(now().plusMonths(2)));
        UUID remove =
                change(
                        owner,
                        scenario,
                        "REMOVE",
                        "INCOME",
                        side,
                        "{\"endDate\":\"%s-28\"}".formatted(now().plusMonths(1)));

        ok(apply(owner, scenario, add, null));
        ok(apply(owner, scenario, edit, incomeVersion(owner, plan.salary())));
        ok(apply(owner, scenario, remove, incomeVersion(owner, side)));

        JsonNode income =
                ok(
                        owner.get(
                                "/api/income?period="
                                        + now().plusMonths(2)
                                        + "&includeInactive=true"));
        assertThat(income.toString()).contains("Gig");
        // Salary 3000 + Gig 200; Side ended on the 28th of next month, so it is gone by then.
        assertThat(summary(owner, now().plusMonths(2)).get("income").asString())
                .isEqualTo("3200.0000");
        assertThat(summary(owner, now().plusMonths(1)).get("income").asString())
                .isEqualTo("2700.0000");
    }

    @Test
    void an_envelope_is_added_edited_and_deleted() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID misc = envelope(owner, "Misc", now().toString(), "50.00");
        UUID scenario = scenario(owner, "Envelopes");
        UUID add =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "ENVELOPE",
                        null,
                        "{\"name\":\"Holiday\",\"month\":\"%s\",\"amount\":\"250.00\"}"
                                .formatted(now()));
        UUID edit =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "ENVELOPE",
                        plan.groceries(),
                        "{\"amount\":\"500.00\"}");
        UUID remove = change(owner, scenario, "REMOVE", "ENVELOPE", misc, "{}");

        ok(apply(owner, scenario, add, null));
        ok(apply(owner, scenario, edit, envelopeVersion(owner, plan.groceries())));
        ok(apply(owner, scenario, remove, envelopeVersion(owner, misc)));

        assertThat(summary(owner, now()).get("envelopesAllocated").asString())
                .isEqualTo("750.0000");
        assertThat(owner.get("/api/envelopes/" + misc).status()).isEqualTo(404);
    }

    @Test
    void the_debt_plans_extra_is_set_through_the_real_plan_update() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Faster");
        UUID change =
                change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"200.00\"}");

        JsonNode applied = ok(apply(owner, scenario, change, planVersion(owner)));

        assertThat(applied.get("targetType").asString()).isEqualTo("DEBT_PLAN");
        assertThat(ok(owner.get("/api/debt-plan")).get("extraAmount").asString())
                .isEqualTo("200.0000");
        assertThat(summary(owner, now().plusMonths(1)).get("debtPlanExtra").asString())
                .isEqualTo("200.0000");
        assertThat(
                        comparison(owner, scenario, now().plusMonths(1))
                                .get("difference")
                                .get("left")
                                .asString())
                .isEqualTo("0.0000");
    }

    @Test
    void a_version_that_is_not_the_real_items_is_a_409_and_nothing_is_written() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        long stale = billVersion(owner, plan.rent()) + 5;

        ApiResponse refused = apply(owner, scenario, change, stale);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("stale-version");
        assertThat(
                        ok(owner.get("/api/bills/" + plan.rent() + "?period=" + next()))
                                .get("expectedAmount")
                                .asString())
                .isEqualTo("900.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void an_edit_with_no_version_is_a_400() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");

        ApiResponse refused = apply(owner, scenario, change, null);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("targetVersion");
    }

    @Test
    void a_retry_finds_no_change_and_is_a_404_so_a_timeout_cannot_apply_twice() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Gym");
        UUID change =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + "}");
        ok(apply(owner, scenario, change, null));

        ApiResponse again = apply(owner, scenario, change, null);

        assertThat(again.status()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills WHERE name = 'Gym'", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void two_applies_of_one_change_at_once_write_once() throws Exception {
        Household household = seedHousehold();
        seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Gym");
        UUID change =
                change(
                        household.owner(),
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + "}");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Callable<ApiResponse>> taps =
                    List.of(
                            () -> apply(household.owner(), scenario, change, null),
                            () -> apply(household.member(), scenario, change, null));
            List<Future<ApiResponse>> results = pool.invokeAll(taps);

            List<Integer> statuses =
                    List.of(results.get(0).get().status(), results.get(1).get().status());

            assertThat(statuses).containsExactlyInAnyOrder(200, 404);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills WHERE name = 'Gym'", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_target_that_is_gone_cannot_be_applied() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Phone");
        UUID change = change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");
        long version = billVersion(owner, plan.phone());
        assertThat(owner.delete("/api/bills/" + plan.phone()).status()).isEqualTo(204);

        ApiResponse refused = apply(owner, scenario, change, version);

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.body()).contains("scenario-change-not-applicable");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_real_refusal_comes_back_as_it_is_and_the_change_stays() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Another Rent");
        UUID change =
                change(
                        owner,
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Rent\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + "}");

        ApiResponse refused = apply(owner, scenario, change, null);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("bill-name-taken");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_bill_that_changed_in_the_real_plan_is_applied_against_the_version_just_shown() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        owner.patch(
                "/api/bills/" + plan.rent(),
                "{\"name\":\"Rent (flat)\",\"version\":%d}"
                        .formatted(billVersion(owner, plan.rent())));

        ok(apply(owner, scenario, change, billVersion(owner, plan.rent())));

        JsonNode bill = ok(owner.get("/api/bills/" + plan.rent() + "?period=" + next()));
        assertThat(bill.get("expectedAmount").asString()).isEqualTo("1500.0000");
        assertThat(bill.get("name").asString()).isEqualTo("Rent (flat)");
    }

    @Test
    void a_viewer_cannot_apply_with_either_transport_and_the_change_stays() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Rent up");
        UUID change =
                change(
                        household.owner(),
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        long version = billVersion(household.owner(), plan.rent());
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "viewer phone");

        assertThat(apply(household.viewer(), scenario, change, version).status()).isEqualTo(403);
        assertThat(apply(phone, scenario, change, version).status()).isEqualTo(403);

        assertThat(
                        ok(household.owner().get("/api/bills/" + plan.rent() + "?period=" + next()))
                                .get("expectedAmount")
                                .asString())
                .isEqualTo("900.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_member_can_apply_with_a_bearer_token() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Rent up");
        UUID change =
                change(
                        household.owner(),
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "member phone");

        ok(apply(phone, scenario, change, billVersion(household.owner(), plan.rent())));

        assertThat(
                        ok(household.owner().get("/api/bills/" + plan.rent() + "?period=" + next()))
                                .get("expectedAmount")
                                .asString())
                .isEqualTo("1500.0000");
    }

    @Test
    void the_session_needs_its_csrf_token_to_apply_and_nobody_unauthenticated_applies() {
        seedHousehold();
        UUID id = UUID.randomUUID();
        ApiClient noToken = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();

        assertThat(
                        noToken.post("/api/scenarios/" + id + "/changes/" + id + "/apply", "{}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        browser()
                                .post("/api/scenarios/" + id + "/changes/" + id + "/apply", "{}")
                                .status())
                .isEqualTo(401);
    }

    @Test
    void a_change_of_another_scenario_and_ids_that_belong_to_nothing_are_a_404() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID mine = scenario(owner, "Mine");
        UUID other = scenario(owner, "Other");
        UUID change =
                change(
                        owner,
                        other,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        long version = billVersion(owner, plan.rent());

        assertThat(apply(owner, mine, change, version).status()).isEqualTo(404);
        assertThat(apply(owner, UUID.randomUUID(), change, version).status()).isEqualTo(404);
        assertThat(apply(owner, other, UUID.randomUUID(), version).status()).isEqualTo(404);
        assertThat(
                        ok(owner.get("/api/bills/" + plan.rent() + "?period=" + next()))
                                .get("expectedAmount")
                                .asString())
                .isEqualTo("900.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void deleting_an_envelope_re_checks_its_version_under_a_lock_and_deletes_nothing_when_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID envelope = envelope(owner, "Misc", now().toString(), "50.00");
        UUID actor = userIdOf(OWNER_EMAIL);
        long version = envelopeVersion(owner, envelope);
        assertThat(
                        owner.patch(
                                        "/api/envelopes/" + envelope,
                                        "{\"version\":%d,\"amount\":\"60.00\"}".formatted(version))
                                .status())
                .isEqualTo(200);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> envelopeService.deleteAtVersion(actor, envelope, version))
                .isInstanceOf(ConflictException.class);

        assertThat(owner.get("/api/envelopes/" + envelope).status()).isEqualTo(200);
        envelopeService.deleteAtVersion(actor, envelope, envelopeVersion(owner, envelope));
        assertThat(owner.get("/api/envelopes/" + envelope).status()).isEqualTo(404);
    }

    // ------------------------------------------------------------------------------- helpers

    private static ApiResponse apply(ApiClient client, UUID scenario, UUID change, Long version) {
        return client.post(
                "/api/scenarios/" + scenario + "/changes/" + change + "/apply",
                version == null ? "{}" : "{\"targetVersion\":%d}".formatted(version));
    }

    private static long billVersion(ApiClient client, UUID bill) {
        return ok(client.get("/api/bills/" + bill + "?period=" + next())).get("version").asLong();
    }

    private static long incomeVersion(ApiClient client, UUID source) {
        return ok(client.get("/api/income/" + source + "?period=" + next()))
                .get("version")
                .asLong();
    }

    private static long envelopeVersion(ApiClient client, UUID envelope) {
        return ok(client.get("/api/envelopes/" + envelope)).get("version").asLong();
    }

    private static long planVersion(ApiClient client) {
        return ok(client.get("/api/debt-plan")).get("version").asLong();
    }
}
