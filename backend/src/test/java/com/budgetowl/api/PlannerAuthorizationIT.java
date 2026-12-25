package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Who may do what with scenarios, under both credential transports (ADR-0018): anyone signed in
 * reads, a {@code VIEWER} never writes, the session needs its CSRF token and a bearer token does
 * not, and something that is not the household's is a {@code 404} whatever its id.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlannerAuthorizationIT extends PlannerTestBase {

    private static final String PAYLOAD = "{\"expectedAmount\":\"1500.00\"}";

    /**
     * Every scenario route, by method and path. {@code AuthorizationIT}'s unauthenticated sweep
     * reads this list too, so a planner route added here without authentication fails there. Any id
     * will do: a 401 comes before the scenario is looked up.
     */
    static List<AuthorizationIT.Endpoint> everyRoute() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        String scenario = "/api/scenarios/" + any;
        return List.of(
                new AuthorizationIT.Endpoint("GET", "/api/scenarios", null),
                new AuthorizationIT.Endpoint("POST", "/api/scenarios", "{\"name\":\"x\"}"),
                new AuthorizationIT.Endpoint("GET", scenario, null),
                new AuthorizationIT.Endpoint("PATCH", scenario, "{\"name\":\"x\",\"version\":0}"),
                new AuthorizationIT.Endpoint("DELETE", scenario, null),
                new AuthorizationIT.Endpoint("POST", scenario + "/changes", "{}"),
                new AuthorizationIT.Endpoint("PATCH", scenario + "/changes/" + any, "{}"),
                new AuthorizationIT.Endpoint("DELETE", scenario + "/changes/" + any, null),
                new AuthorizationIT.Endpoint("POST", scenario + "/changes/" + any + "/apply", "{}"),
                new AuthorizationIT.Endpoint("GET", scenario + "/comparison", null),
                new AuthorizationIT.Endpoint("GET", scenario + "/months", null));
    }

    @Test
    void every_route_refuses_a_caller_who_is_not_signed_in() {
        seedHousehold();
        // Holds a CSRF token and no credential: what a browser has before it signs in. Without the
        // token a write is refused for that first, and the 401 would prove nothing.
        ApiClient nobody = browser();

        for (AuthorizationIT.Endpoint route : everyRoute()) {
            assertThat(route.callWith(nobody).status()).as(route.toString()).isEqualTo(401);
        }
    }

    /**
     * The closest case to another household's scenario an instance can hold (ADR-0026): a real id
     * that was the household's and is now deleted. Its twelve months are a 404 like any other.
     */
    @Test
    void a_deleted_scenarios_months_are_a_404() {
        Household household = seedHousehold();
        seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Gone soon");
        assertThat(household.owner().get("/api/scenarios/" + scenario + "/months").status())
                .isEqualTo(200);

        assertThat(household.owner().delete("/api/scenarios/" + scenario).status()).isEqualTo(204);

        assertThat(household.owner().get("/api/scenarios/" + scenario + "/months").status())
                .isEqualTo(404);
        assertThat(household.viewer().get("/api/scenarios/" + scenario + "/months").status())
                .isEqualTo(404);
    }

    @Test
    void a_viewer_reads_everything_and_writes_nothing_on_the_web() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Shared");
        UUID change = change(household.owner(), scenario, "EDIT", "BILL", plan.rent(), PAYLOAD);

        assertViewerReadsAndNeverWrites(household.viewer(), scenario, change, plan);
    }

    @Test
    void a_viewer_reads_everything_and_writes_nothing_with_a_bearer_token() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Shared");
        UUID change = change(household.owner(), scenario, "EDIT", "BILL", plan.rent(), PAYLOAD);
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "viewer phone");

        assertViewerReadsAndNeverWrites(phone, scenario, change, plan);
    }

    private void assertViewerReadsAndNeverWrites(
            ApiClient viewer, UUID scenario, UUID change, Plan plan) {
        assertThat(viewer.get("/api/scenarios").status()).isEqualTo(200);
        assertThat(viewer.get("/api/scenarios/" + scenario).status()).isEqualTo(200);
        assertThat(viewer.get("/api/scenarios/" + scenario + "/comparison").status())
                .isEqualTo(200);
        assertThat(viewer.get("/api/scenarios/" + scenario + "/months").status()).isEqualTo(200);

        assertThat(viewer.post("/api/scenarios", "{\"name\":\"Mine\"}").status()).isEqualTo(403);
        assertThat(
                        viewer.patch(
                                        "/api/scenarios/" + scenario,
                                        "{\"name\":\"Mine\",\"version\":0}")
                                .status())
                .isEqualTo(403);
        assertThat(viewer.delete("/api/scenarios/" + scenario).status()).isEqualTo(403);
        assertThat(addChange(viewer, scenario, "EDIT", "BILL", plan.phone(), PAYLOAD).status())
                .isEqualTo(403);
        assertThat(
                        viewer.patch(
                                        "/api/scenarios/" + scenario + "/changes/" + change,
                                        "{\"payload\":" + PAYLOAD + "}")
                                .status())
                .isEqualTo(403);
        assertThat(viewer.delete("/api/scenarios/" + scenario + "/changes/" + change).status())
                .isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenarios", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_member_writes_with_either_transport_and_the_owner_sees_it() {
        Household household = seedHousehold();
        Plan plan = seedPlan(household.owner());
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "member phone");

        UUID fromWeb = scenario(household.member(), "From the web");
        UUID fromPhone = scenario(phone, "From the phone");
        change(phone, fromPhone, "EDIT", "BILL", plan.rent(), PAYLOAD);

        assertThat(household.owner().get("/api/scenarios/" + fromWeb).status()).isEqualTo(200);
        assertThat(
                        ok(household.owner().get("/api/scenarios/" + fromPhone))
                                .get("changeCount")
                                .asInt())
                .isEqualTo(1);
    }

    @Test
    void a_write_on_the_session_without_its_csrf_token_is_refused_and_a_bearer_one_needs_none() {
        seedHousehold();
        ApiClient noToken = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();

        assertThat(noToken.post("/api/scenarios", "{\"name\":\"x\"}").status()).isEqualTo(403);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenarios", Long.class)).isZero();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "owner phone");
        assertThat(phone.post("/api/scenarios", "{\"name\":\"x\"}").status()).isEqualTo(201);
    }

    @Test
    void a_scenario_that_does_not_exist_is_a_404_on_every_route() {
        ApiClient owner = seedHousehold().owner();
        UUID missing = UUID.randomUUID();

        assertNotFoundEverywhere(owner, missing, UUID.randomUUID());
    }

    private void assertNotFoundEverywhere(ApiClient client, UUID scenario, UUID change) {
        assertThat(client.get("/api/scenarios/" + scenario).status()).isEqualTo(404);
        assertThat(
                        client.patch("/api/scenarios/" + scenario, "{\"name\":\"x\",\"version\":0}")
                                .status())
                .isEqualTo(404);
        assertThat(client.delete("/api/scenarios/" + scenario).status()).isEqualTo(404);
        assertThat(addChange(client, scenario, "REMOVE", "BILL", UUID.randomUUID(), "{}").status())
                .isEqualTo(404);
        assertThat(
                        client.patch(
                                        "/api/scenarios/" + scenario + "/changes/" + change,
                                        "{\"payload\":" + PAYLOAD + "}")
                                .status())
                .isEqualTo(404);
        assertThat(client.delete("/api/scenarios/" + scenario + "/changes/" + change).status())
                .isEqualTo(404);
        assertThat(client.get("/api/scenarios/" + scenario + "/comparison").status())
                .isEqualTo(404);
        assertThat(client.get("/api/scenarios/" + scenario + "/months").status()).isEqualTo(404);
        assertThat(
                        client.post(
                                        "/api/scenarios",
                                        "{\"name\":\"x\",\"copyOf\":\"" + scenario + "\"}")
                                .status())
                .isEqualTo(404);
    }

    /**
     * An instance holds one household (ADR-0026, {@code uq_households_singleton}), so there is no
     * second household to plant a row in. What is left to prove is that an id which is not the
     * household's item of that kind (a random one, another kind's, a deleted one) is the same 404.
     */
    @Test
    void a_target_that_is_not_an_item_of_that_kind_in_this_household_is_a_404_and_writes_nothing() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Mine");
        UUID nothing = UUID.randomUUID();

        assertThat(addChange(owner, scenario, "EDIT", "BILL", nothing, PAYLOAD).status())
                .isEqualTo(404);
        assertThat(addChange(owner, scenario, "REMOVE", "BILL", plan.salary(), "{}").status())
                .as("an income source's id is not a bill")
                .isEqualTo(404);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "ENVELOPE",
                                        plan.rent(),
                                        "{\"amount\":\"9.00\"}")
                                .status())
                .as("a bill's id is not an envelope")
                .isEqualTo(404);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "INCOME",
                                        plan.rent(),
                                        "{\"amount\":\"1\"}")
                                .status())
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isZero();
    }

    @Test
    void a_target_id_that_belongs_to_no_household_that_has_since_gone_is_stale_not_an_error() {
        // A change whose target vanishes after it was made reads as TARGET_GONE
        // (ScenarioIdentityIT);
        // here a row planted around the application, naming an id no household has, does the same.
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Planted");
        UUID household =
                jdbc.queryForObject("SELECT household_id FROM scenarios LIMIT 1", UUID.class);
        jdbc.update(
                "INSERT INTO scenario_changes (id, household_id, scenario_id, seq, kind,"
                        + " target_type, target_id, target_version, target_name, payload)"
                        + " VALUES (gen_random_uuid(), ?, ?, 1, 'EDIT', 'BILL', ?, 0, 'Ghost',"
                        + " ?::jsonb)",
                household,
                scenario,
                UUID.randomUUID(),
                PAYLOAD);

        var compared = comparison(owner, scenario, NOW.plusMonths(1));

        assertThat(compared.get("changes").get(0).get("status").asString())
                .isEqualTo("TARGET_GONE");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("0.0000");
        assertThat(compared.get("bills").get(0).get("mark").asString()).isEqualTo("STALE");
        assertThat(compared.get("bills").get(0).get("needsLook").asBoolean()).isTrue();
    }

    @Test
    void a_malformed_request_is_a_400_naming_the_field() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Bad requests");

        assertThat(owner.post("/api/scenarios", "{\"name\":\"\"}").status()).isEqualTo(400);
        assertThat(owner.post("/api/scenarios", "{\"name\":\"" + "x".repeat(81) + "\"}").status())
                .isEqualTo(400);
        assertThat(addChange(owner, scenario, "EDIT", "BILL", plan.rent(), "{}").status())
                .isEqualTo(400);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "BILL",
                                        plan.rent(),
                                        "{\"expectedAmount\":\"12.00\",\"surprise\":true}")
                                .status())
                .as("an unknown field is refused, not ignored")
                .isEqualTo(400);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "BILL",
                                        plan.rent(),
                                        "{\"expectedAmount\":12.5}")
                                .status())
                .as("an amount is a string, never a JSON number")
                .isEqualTo(400);
        assertThat(
                        addChange(
                                        owner,
                                        scenario,
                                        "EDIT",
                                        "BILL",
                                        plan.rent(),
                                        "{\"expectedAmount\":\"-5\"}")
                                .status())
                .isEqualTo(400);
        assertThat(addChange(owner, scenario, "ADD", "BILL", plan.rent(), PAYLOAD).status())
                .as("an added item is given its id by the server")
                .isEqualTo(400);
        assertThat(addChange(owner, scenario, "EDIT", "BILL", null, PAYLOAD).status())
                .isEqualTo(400);
        assertThat(
                        owner.post(
                                        "/api/scenarios/" + scenario + "/changes",
                                        "{\"kind\":0,\"targetType\":\"BILL\",\"payload\":{}}")
                                .status())
                .as("an enum is never its ordinal")
                .isEqualTo(400);
        assertThat(addChange(owner, scenario, "ADD", "DEBT_PLAN", null, "{}").status())
                .isEqualTo(400);
        assertThat(
                        owner.post("/api/scenarios/" + scenario + "/changes", "{\"kind\":\"EDIT\"}")
                                .status())
                .isEqualTo(400);
        assertThat(
                        owner.get("/api/scenarios/" + scenario + "/comparison?month=not-a-month")
                                .status())
                .isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isZero();
    }
}
