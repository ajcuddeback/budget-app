package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.planner.service.ComparisonRateLimiter;
import com.budgetowl.planner.service.PlannerService;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;

/** The planner's limits, each refused with its own code and nothing written past it. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlannerLimitsIT extends PlannerTestBase {

    private static final String NEW_BILL =
            "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":" + MONTHLY_15 + "}";

    @Test
    void the_limits_are_the_owners_decision() {
        assertThat(PlannerService.MAXIMUM_SCENARIOS).isEqualTo(10);
        assertThat(PlannerService.MAXIMUM_CHANGES).isEqualTo(100);
        assertThat(ComparisonRateLimiter.PERMITTED_PER_WINDOW).isEqualTo(30);
    }

    @Test
    void the_eleventh_scenario_is_refused() {
        ApiClient owner = seedHousehold().owner();
        for (int number = 1; number <= 10; number++) {
            scenario(owner, "Scenario " + number);
        }

        ApiResponse refused = owner.post("/api/scenarios", "{\"name\":\"One too many\"}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("scenario-limit-reached");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenarios", Long.class))
                .isEqualTo(10L);
    }

    @Test
    void duplicating_a_scenario_counts_against_the_limit_and_copies_its_changes() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID original = scenario(owner, "Original");
        change(owner, original, "EDIT", "BILL", plan.rent(), "{\"expectedAmount\":\"1500.00\"}");
        change(owner, original, "ADD", "BILL", null, NEW_BILL);

        UUID copy =
                created(
                        owner.post(
                                "/api/scenarios",
                                "{\"name\":\"Copy\",\"copyOf\":\"" + original + "\"}"),
                        "a copy");

        assertThat(ok(owner.get("/api/scenarios/" + copy)).get("changeCount").asInt()).isEqualTo(2);
        assertThat(
                        comparison(owner, copy, now().plusMonths(1))
                                .get("difference")
                                .get("left")
                                .asString())
                .isEqualTo(
                        comparison(owner, original, now().plusMonths(1))
                                .get("difference")
                                .get("left")
                                .asString());
        for (int number = 3; number <= 10; number++) {
            scenario(owner, "Scenario " + number);
        }
        assertThat(
                        owner.post(
                                        "/api/scenarios",
                                        "{\"name\":\"Over\",\"copyOf\":\"" + original + "\"}")
                                .status())
                .isEqualTo(409);
    }

    @Test
    void a_scenario_name_is_unique_in_the_household_ignoring_case() {
        ApiClient owner = seedHousehold().owner();
        UUID first = scenario(owner, "New job");

        ApiResponse again = owner.post("/api/scenarios", "{\"name\":\"NEW JOB\"}");
        UUID other = scenario(owner, "Other");
        long version = ok(owner.get("/api/scenarios/" + other)).get("version").asLong();
        ApiResponse rename =
                owner.patch(
                        "/api/scenarios/" + other,
                        "{\"name\":\" new job \",\"version\":%d}".formatted(version));

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body()).contains("scenario-name-taken");
        assertThat(rename.status()).isEqualTo(409);
        assertThat(ok(owner.get("/api/scenarios/" + first)).get("name").asString())
                .isEqualTo("New job");
    }

    @Test
    void renaming_with_a_stale_version_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID id = scenario(owner, "Before");
        long version = ok(owner.get("/api/scenarios/" + id)).get("version").asLong();
        assertThat(
                        owner.patch(
                                        "/api/scenarios/" + id,
                                        "{\"name\":\"After\",\"version\":%d}".formatted(version))
                                .status())
                .isEqualTo(200);

        ApiResponse stale =
                owner.patch(
                        "/api/scenarios/" + id,
                        "{\"name\":\"Again\",\"version\":%d}".formatted(version));

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.body()).contains("stale-version");
    }

    @Test
    void the_hundred_and_first_change_is_refused() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Everything");
        for (int number = 1; number <= 100; number++) {
            change(owner, scenario, "ADD", "BILL", null, NEW_BILL);
        }

        ApiResponse refused = addChange(owner, scenario, "ADD", "BILL", null, NEW_BILL);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("scenario-change-limit-reached");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scenario_changes", Long.class))
                .isEqualTo(100L);
    }

    @Test
    void a_scenario_changes_an_item_once_and_a_second_edit_names_the_first() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent");
        UUID first =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");

        ApiResponse second =
                addChange(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1600.00\"}");

        assertThat(second.status()).isEqualTo(409);
        assertThat(second.body()).contains("scenario-change-exists").contains(first.toString());
        ApiResponse replaced =
                owner.patch(
                        "/api/scenarios/" + scenario + "/changes/" + first,
                        "{\"payload\":{\"expectedAmount\":\"1600.00\"}}");
        assertThat(replaced.status()).isEqualTo(200);
        assertThat(
                        comparison(owner, scenario, now().plusMonths(1))
                                .get("difference")
                                .get("left")
                                .asString())
                .isEqualTo("-700.0000");
    }

    @Test
    void a_payload_over_eight_kilobytes_is_refused_by_the_service_and_by_the_database() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Big");

        ApiResponse refused =
                addChange(
                        owner,
                        scenario,
                        "ADD",
                        "BILL",
                        null,
                        "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":"
                                + MONTHLY_15
                                + ",\"padding\":\""
                                + "x".repeat(8200)
                                + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("payload");
        UUID household =
                jdbc.queryForObject("SELECT household_id FROM scenarios LIMIT 1", UUID.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO scenario_changes (id, household_id,"
                                                + " scenario_id, seq, kind, target_type, target_id,"
                                                + " target_name, payload) VALUES"
                                                + " (gen_random_uuid(), ?, ?, 1, 'ADD', 'BILL', ?,"
                                                + " 'Gym', ?::jsonb)",
                                        household,
                                        scenario,
                                        UUID.randomUUID(),
                                        "{\"padding\":\"" + "x".repeat(8200) + "\"}"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void a_month_is_this_month_up_to_twenty_four_months_ahead() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Horizon");

        assertThat(comparison(owner, scenario, now()).get("month").asString())
                .isEqualTo(now().toString());
        assertThat(comparison(owner, scenario, now().plusMonths(24)).get("month").asString())
                .isEqualTo(now().plusMonths(24).toString());
        for (String refused :
                new String[] {now().minusMonths(1).toString(), now().plusMonths(25).toString()}) {
            ApiResponse response =
                    owner.get("/api/scenarios/" + scenario + "/comparison?month=" + refused);
            assertThat(response.status()).as(refused).isEqualTo(400);
            assertThat(response.body()).contains("month");
        }
    }

    @Test
    void the_thirty_first_comparison_in_a_minute_is_a_429_with_a_retry_after() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Busy");
        for (int read = 1; read <= 30; read++) {
            assertThat(owner.get("/api/scenarios/" + scenario + "/comparison").status())
                    .as("read %d", read)
                    .isEqualTo(200);
        }

        ApiResponse refused = owner.get("/api/scenarios/" + scenario + "/comparison");

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.header("Retry-After")).isPresent();
    }

    @Test
    void the_twelve_month_run_counts_as_one_read_against_the_same_limit() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Busy");
        for (int read = 1; read <= 29; read++) {
            assertThat(owner.get("/api/scenarios/" + scenario + "/comparison").status())
                    .as("read %d", read)
                    .isEqualTo(200);
        }
        assertThat(owner.get("/api/scenarios/" + scenario + "/months").status()).isEqualTo(200);

        ApiResponse refused = owner.get("/api/scenarios/" + scenario + "/months");

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.header("Retry-After")).isPresent();
    }

    @Test
    void the_limit_is_per_person_so_one_member_cannot_lock_out_another() {
        Household household = seedHousehold();
        UUID scenario = scenario(household.owner(), "Busy");
        for (int read = 1; read <= 31; read++) {
            household.owner().get("/api/scenarios/" + scenario + "/comparison");
        }

        JsonNode other = ok(household.member().get("/api/scenarios/" + scenario + "/comparison"));

        assertThat(other.get("month").asString()).isEqualTo(now().plusMonths(1).toString());
    }

    @Test
    void the_list_and_one_scenario_are_under_the_same_limit_as_the_comparison() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Busy");
        for (int read = 1; read <= 10; read++) {
            assertThat(owner.get("/api/scenarios/" + scenario + "/comparison").status())
                    .isEqualTo(200);
            assertThat(owner.get("/api/scenarios").status()).isEqualTo(200);
            assertThat(owner.get("/api/scenarios/" + scenario).status()).isEqualTo(200);
        }

        assertThat(owner.get("/api/scenarios").status()).isEqualTo(429);
        ApiResponse one = owner.get("/api/scenarios/" + scenario);
        assertThat(one.status()).isEqualTo(429);
        assertThat(one.header("Retry-After")).isPresent();
        assertThat(owner.get("/api/scenarios/" + scenario + "/comparison").status()).isEqualTo(429);
    }

    @Test
    void a_write_is_not_counted_as_a_read_of_its_own_answer() {
        ApiClient owner = seedHousehold().owner();
        for (int number = 1; number <= 9; number++) {
            scenario(owner, "Scenario " + number);
        }
        UUID last = scenario(owner, "Last");
        for (int read = 1; read <= 30; read++) {
            assertThat(owner.get("/api/scenarios/" + last).status())
                    .as("read %d", read)
                    .isEqualTo(200);
        }
    }
}
