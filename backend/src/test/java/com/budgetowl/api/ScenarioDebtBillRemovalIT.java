package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * #135: removing, in a scenario, a bill that pays a debt answers "how much would I have left if
 * that debt were gone". The scenario also drops the debt's minimum; the real plan is untouched, and
 * applying the change back still only retires the bill. The planner moves no money (CLAUDE.md #13):
 * every figure here is a planning figure, and no account or balance is read or written.
 *
 * <p>Figures from the demo plan ({@link PlannerTestBase#seedPlan}): the car payment is 342, it is
 * the Car loan's own bill, and the Visa's 185 is a debt with no bill.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioDebtBillRemovalIT extends PlannerTestBase {

    private static YearMonth next() {
        return now().plusMonths(1);
    }

    @Test
    void removing_a_debts_bill_raises_what_is_left_by_the_bill_and_drops_the_debt_payment() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No car loan");
        change(owner, scenario, "REMOVE", "BILL", plan.carPayment(), "{}");

        for (YearMonth month : new YearMonth[] {now(), next(), now().plusMonths(6)}) {
            JsonNode compared = comparison(owner, scenario, month);
            JsonNode real = compared.get("real");
            JsonNode scenarioSide = compared.get("scenario");
            JsonNode difference = compared.get("difference");

            assertThat(difference.get("left").asString()).isEqualTo("342.0000");
            assertThat(difference.get("committed").asString()).isEqualTo("-342.0000");
            assertThat(difference.get("debtPayments").asString()).isEqualTo("-342.0000");
            assertThat(difference.get("billsExcludingDebts").asString()).isEqualTo("0.0000");
            // Only the Visa's 185 is left of the debt payments; the car loan's is gone.
            assertThat(scenarioSide.get("debtPayments").asString()).isEqualTo("185.0000");
            assertThat(real.get("debtPayments").asString()).isEqualTo("527.0000");
            // The plan's own extra is not touched by it.
            assertThat(compared.get("debtPlanExtra").get("scenario").asString())
                    .isEqualTo(compared.get("debtPlanExtra").get("real").asString());
        }
    }

    @Test
    void the_line_and_the_change_say_which_debt_goes_with_the_bill() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No car loan");
        change(owner, scenario, "REMOVE", "BILL", plan.carPayment(), "{}");

        JsonNode compared = comparison(owner, scenario, next());

        JsonNode line = line(compared.get("bills"), "Car payment");
        assertThat(line.get("mark").asString()).isEqualTo("REMOVED");
        assertThat(line.get("debtRemoved").get("debtName").asString()).isEqualTo("Car loan");
        assertThat(line.get("debtRemoved").get("debtId").asString()).isNotBlank();
        JsonNode inComparison = compared.get("changes").get(0);
        assertThat(inComparison.get("debtRemoved").get("debtName").asString())
                .isEqualTo("Car loan");
        // The scenario read (what the apply confirmation is built from) says it too.
        JsonNode inScenario = ok(owner.get("/api/scenarios/" + scenario)).get("changes").get(0);
        assertThat(inScenario.get("debtRemoved").get("debtName").asString()).isEqualTo("Car loan");
        // Other bills carry no such field.
        assertThat(line(compared.get("bills"), "Rent").get("debtRemoved").isNull()).isTrue();
    }

    @Test
    void a_removed_bill_that_pays_no_debt_behaves_as_before() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No phone");
        change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");

        JsonNode compared = comparison(owner, scenario, next());

        assertThat(compared.get("difference").get("left").asString()).isEqualTo("30.0000");
        assertThat(compared.get("difference").get("debtPayments").asString()).isEqualTo("0.0000");
        assertThat(line(compared.get("bills"), "Phone").get("debtRemoved").isNull()).isTrue();
        assertThat(compared.get("changes").get(0).get("debtRemoved").isNull()).isTrue();
    }

    @Test
    void the_debt_plans_extra_is_unchanged_and_still_comes_off_what_is_left() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No car loan, extra 100");
        change(owner, scenario, "REMOVE", "BILL", plan.carPayment(), "{}");
        change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"100.00\"}");

        JsonNode compared = comparison(owner, scenario, next());

        assertThat(compared.get("debtPlanExtra").get("scenario").asString()).isEqualTo("100.0000");
        // +342 for the bill and its minimum, -100 for the extra the scenario sets.
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("242.0000");
    }

    @Test
    void applying_the_removal_only_retires_the_bill_and_the_real_left_does_not_move() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No car loan");
        UUID change = change(owner, scenario, "REMOVE", "BILL", plan.carPayment(), "{}");
        String leftBefore = summary(owner, next()).get("left").asString();
        String debtsBefore = summary(owner, next()).get("debtPayments").asString();
        long version =
                ok(owner.get("/api/bills/" + plan.carPayment() + "?period=" + next()))
                        .get("version")
                        .asLong();

        ok(
                owner.post(
                        "/api/scenarios/" + scenario + "/changes/" + change + "/apply",
                        "{\"targetVersion\":%d}".formatted(version)));

        JsonNode bill = ok(owner.get("/api/bills/" + plan.carPayment() + "?period=" + next()));
        assertThat(bill.get("active").asBoolean()).isFalse();
        // The debt is still there and still counts its minimum in the real budget.
        JsonNode after = summary(owner, next());
        assertThat(after.get("left").asString()).isEqualTo(leftBefore);
        assertThat(after.get("debtPayments").asString()).isEqualTo(debtsBefore);
        assertThat(after.get("debtPayments").asString()).isEqualTo("527.0000");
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
