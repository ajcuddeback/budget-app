package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The pin the issue asks for (#54): a scenario nobody has edited <b>is</b> the real plan, to the
 * cent, in every month, with debts in it. The scenario column is computed by the same summary
 * function as the real column, over inputs the overlay rebuilt, so this fails the day the overlay
 * stops being the identity.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioIdentityIT extends PlannerTestBase {

    private static final int[] MONTHS_AHEAD = {0, 1, 2, 3, 4, 7, 24};

    @Test
    void an_unedited_scenario_equals_the_live_summary_in_every_month_with_debts_present() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Nothing changed");

        for (int ahead : MONTHS_AHEAD) {
            YearMonth month = now().plusMonths(ahead);
            JsonNode live = summary(owner, month);
            JsonNode compared = comparison(owner, scenario, month);

            for (String figure : FIGURES) {
                assertThat(compared.get("real").get(figure).asString())
                        .as("real %s in %s", figure, month)
                        .isEqualTo(live.get(figure).asString());
                assertThat(compared.get("scenario").get(figure).asString())
                        .as("scenario %s in %s", figure, month)
                        .isEqualTo(live.get(figure).asString());
                assertThat(compared.get("difference").get(figure).asString())
                        .as("difference %s in %s", figure, month)
                        .isEqualTo("0.0000");
            }
        }
    }

    @Test
    void the_plan_has_the_debts_the_identity_is_pinned_over() {
        Household household = seedHousehold();
        seedPlan(household.owner());

        JsonNode live = summary(household.owner(), now().plusMonths(1));

        assertThat(live.get("debtCount").asInt()).isEqualTo(2);
        assertThat(live.get("debtPayments").asString()).isEqualTo("527.0000");
        // 2400 - (900 + 30 + 342) - 400 - 185 - 110: the car payment is counted once.
        assertThat(live.get("left").asString()).isEqualTo("433.0000");
    }

    @Test
    void every_line_of_an_unedited_scenario_is_the_same_on_both_sides_and_unmarked() {
        Household household = seedHousehold();
        seedPlan(household.owner());
        UUID scenario = scenario(household.owner(), "Nothing changed");

        JsonNode compared = comparison(household.owner(), scenario, now().plusMonths(1));

        for (String group : new String[] {"bills", "income", "envelopes"}) {
            assertThat(compared.get(group)).as(group).isNotEmpty();
            for (JsonNode line : compared.get(group)) {
                assertThat(line.get("scenario").asString()).isEqualTo(line.get("real").asString());
                assertThat(line.get("mark").isNull()).isTrue();
            }
        }
    }

    @Test
    void a_scenario_whose_changes_are_all_stale_equals_the_real_plan() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent goes up");
        change(owner, scenario, "EDIT", "BILL", plan.rent(), "{\"expectedAmount\":\"1500.00\"}");
        change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");
        // The real bills are deleted after the changes were made: the changes now name nothing.
        assertThat(owner.delete("/api/bills/" + plan.rent()).status()).isEqualTo(204);
        assertThat(owner.delete("/api/bills/" + plan.phone()).status()).isEqualTo(204);

        for (int ahead : MONTHS_AHEAD) {
            YearMonth month = now().plusMonths(ahead);
            JsonNode live = summary(owner, month);
            JsonNode compared = comparison(owner, scenario, month);

            for (String figure : FIGURES) {
                assertThat(compared.get("scenario").get(figure).asString())
                        .as("scenario %s in %s", figure, month)
                        .isEqualTo(live.get(figure).asString());
            }
            for (JsonNode change : compared.get("changes")) {
                assertThat(change.get("status").asString()).isEqualTo("TARGET_GONE");
            }
        }
    }

    @Test
    void adding_a_change_and_then_undoing_it_restores_the_identity() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Try and undo");
        UUID change =
                change(
                        owner,
                        scenario,
                        "EDIT",
                        "BILL",
                        plan.rent(),
                        "{\"expectedAmount\":\"1500.00\"}");
        YearMonth month = now().plusMonths(2);
        assertThat(comparison(owner, scenario, month).get("difference").get("left").asString())
                .isEqualTo("-600.0000");

        assertThat(owner.delete("/api/scenarios/" + scenario + "/changes/" + change).status())
                .isEqualTo(204);

        JsonNode compared = comparison(owner, scenario, month);
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("0.0000");
        assertThat(compared.get("scenario").get("left").asString())
                .isEqualTo(summary(owner, month).get("left").asString());
    }
}
