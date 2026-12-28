package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What a change does to one month, with the figures worked out by hand from the demo plan ({@link
 * PlannerTestBase#seedPlan}): income 2,400; bills 900 + 30 + 342; groceries 400; the Visa's 185; a
 * goal's 110; so What's left is 433 in every month the groceries envelope exists.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ScenarioDifferenceIT extends PlannerTestBase {

    @Test
    void a_new_income_source_raises_what_is_left_and_is_marked_added() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Side gig");
        change(
                owner,
                scenario,
                "ADD",
                "INCOME",
                null,
                "{\"name\":\"Side gig\",\"amount\":\"500.00\",\"schedule\":" + MONTHLY_1 + "}");

        JsonNode compared = comparison(owner, scenario, now().plusMonths(1));

        assertThat(compared.get("real").get("left").asString()).isEqualTo("433.0000");
        assertThat(compared.get("scenario").get("left").asString()).isEqualTo("933.0000");
        assertThat(compared.get("scenario").get("income").asString()).isEqualTo("2900.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("500.0000");
        JsonNode line = line(compared.get("income"), "Side gig");
        assertThat(line.get("real").isNull()).isTrue();
        assertThat(line.get("scenario").asString()).isEqualTo("500.0000");
        assertThat(line.get("mark").asString()).isEqualTo("ADDED");
    }

    @Test
    void a_raise_from_a_month_changes_that_month_and_after_and_not_the_months_before() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "A raise");
        change(
                owner,
                scenario,
                "EDIT",
                "INCOME",
                plan.salary(),
                "{\"amount\":\"3000.00\",\"effectiveFrom\":\"%s-01\"}"
                        .formatted(now().plusMonths(3)));

        assertThat(difference(owner, scenario, now().plusMonths(2))).isEqualTo("0.0000");
        assertThat(difference(owner, scenario, now().plusMonths(3))).isEqualTo("600.0000");
        assertThat(difference(owner, scenario, now().plusMonths(4))).isEqualTo("600.0000");
        JsonNode line =
                line(comparison(owner, scenario, now().plusMonths(3)).get("income"), "Salary");
        assertThat(line.get("real").asString()).isEqualTo("2400.0000");
        assertThat(line.get("scenario").asString()).isEqualTo("3000.0000");
        assertThat(line.get("mark").asString()).isEqualTo("EDITED");
    }

    @Test
    void a_new_bill_lowers_what_is_left_by_its_amount_and_is_marked_added() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Gym");
        change(
                owner,
                scenario,
                "ADD",
                "BILL",
                null,
                "{\"name\":\"Gym\",\"expectedAmount\":\"40.00\",\"schedule\":{\"kind\":\"MONTHLY\","
                        + "\"dayOfMonth\":10}}");

        JsonNode compared = comparison(owner, scenario, now().plusMonths(1));

        assertThat(compared.get("difference").get("left").asString()).isEqualTo("-40.0000");
        assertThat(compared.get("difference").get("committed").asString()).isEqualTo("40.0000");
        assertThat(compared.get("difference").get("billsExcludingDebts").asString())
                .isEqualTo("40.0000");
        JsonNode line = line(compared.get("bills"), "Gym");
        assertThat(line.get("real").isNull()).isTrue();
        assertThat(line.get("mark").asString()).isEqualTo("ADDED");
    }

    @Test
    void a_bill_that_starts_next_month_changes_nothing_this_month() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Starts next month");
        change(
                owner,
                scenario,
                "ADD",
                "BILL",
                null,
                "{\"name\":\"Course\",\"expectedAmount\":\"80.00\",\"schedule\":"
                        + MONTHLY_15
                        + ",\"startDate\":\"%s-01\"}".formatted(now().plusMonths(1)));

        assertThat(difference(owner, scenario, now())).isEqualTo("0.0000");
        assertThat(difference(owner, scenario, now().plusMonths(1))).isEqualTo("-80.0000");
    }

    @Test
    void removing_a_bill_retires_it_and_frees_its_amount() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "No phone");
        change(owner, scenario, "REMOVE", "BILL", plan.phone(), "{}");

        JsonNode compared = comparison(owner, scenario, now().plusMonths(1));

        assertThat(compared.get("difference").get("left").asString()).isEqualTo("30.0000");
        JsonNode line = line(compared.get("bills"), "Phone");
        assertThat(line.get("real").asString()).isEqualTo("30.0000");
        assertThat(line.get("scenario").isNull()).isTrue();
        assertThat(line.get("mark").asString()).isEqualTo("REMOVED");
    }

    @Test
    void editing_a_bill_amount_moves_what_is_left_by_the_difference() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        change(owner, scenario, "EDIT", "BILL", plan.rent(), "{\"expectedAmount\":\"1500.00\"}");

        assertThat(difference(owner, scenario, now().plusMonths(2))).isEqualTo("-600.0000");
    }

    @Test
    void an_envelope_edit_changes_its_own_month_only() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "More groceries");
        change(owner, scenario, "EDIT", "ENVELOPE", plan.groceries(), "{\"amount\":\"500.00\"}");

        assertThat(difference(owner, scenario, now())).isEqualTo("-100.0000");
        assertThat(difference(owner, scenario, now().plusMonths(1))).isEqualTo("0.0000");
    }

    @Test
    void a_scenario_that_cuts_an_overspent_envelope_counts_what_was_spent_and_the_columns_add_up() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        spend(owner, plan.groceries(), "150.00");
        UUID scenario = scenario(owner, "Smaller groceries");
        change(owner, scenario, "EDIT", "ENVELOPE", plan.groceries(), "{\"amount\":\"100.00\"}");

        JsonNode compared = comparison(owner, scenario, now());

        // 400 allocated and 150 spent counts 400. At 100 allocated the 150 spent counts 150: the
        // 50 past the plan is over plan, so the scenario frees 250, not 300.
        assertThat(compared.get("real").get("overPlan").asString()).isEqualTo("0.0000");
        assertThat(compared.get("scenario").get("overPlan").asString()).isEqualTo("50.0000");
        assertThat(compared.get("scenario").get("envelopesAllocated").asString())
                .isEqualTo("100.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("250.0000");
        assertThat(compared.get("difference").get("committed").asString()).isEqualTo("-250.0000");
        assertColumnAddsUp(compared.get("real"));
        assertColumnAddsUp(compared.get("scenario"));
        assertColumnAddsUp(compared.get("difference"));
    }

    @Test
    void a_removed_envelope_keeps_its_spending_as_over_plan() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        spend(owner, plan.groceries(), "150.00");
        UUID scenario = scenario(owner, "No groceries");
        change(owner, scenario, "REMOVE", "ENVELOPE", plan.groceries(), "{}");

        JsonNode compared = comparison(owner, scenario, now());

        // The 400 stops being set aside; what was already spent from it has not stopped.
        assertThat(compared.get("scenario").get("envelopesAllocated").asString())
                .isEqualTo("0.0000");
        assertThat(compared.get("scenario").get("overPlan").asString()).isEqualTo("150.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("250.0000");
        assertColumnAddsUp(compared.get("real"));
        assertColumnAddsUp(compared.get("scenario"));
        JsonNode line = line(compared.get("envelopes"), "Groceries");
        assertThat(line.get("mark").asString()).isEqualTo("REMOVED");
    }

    @Test
    void a_new_envelope_starts_with_nothing_spent_and_adds_no_over_plan() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Holiday");
        change(
                owner,
                scenario,
                "ADD",
                "ENVELOPE",
                null,
                "{\"name\":\"Holiday\",\"month\":\"%s\",\"amount\":\"250.00\"}".formatted(now()));

        JsonNode compared = comparison(owner, scenario, now());

        assertThat(compared.get("difference").get("overPlan").asString()).isEqualTo("0.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("-250.0000");
        assertColumnAddsUp(compared.get("scenario"));
    }

    @Test
    void unowned_spending_is_the_same_in_both_columns_whatever_category_it_is_filed_under() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        Plan plan = seedPlan(owner);
        UUID checking = createAccount(owner, "Checking", "1111");
        createTransaction(
                owner,
                checking,
                now().atDay(1).toString(),
                "-150.00",
                seededCategoryId("Groceries"));
        UUID scenario = scenario(owner, "Smaller groceries");
        change(owner, scenario, "EDIT", "ENVELOPE", plan.groceries(), "{\"amount\":\"300.00\"}");

        JsonNode compared = comparison(owner, scenario, now());

        // The row is not linked to the envelope, so editing the envelope neither covers it nor
        // uncovers it: it is 150 of notInPlan before and after, and only the 100 moves.
        assertThat(compared.get("real").get("notInPlan").asString()).isEqualTo("150.0000");
        assertThat(compared.get("scenario").get("notInPlan").asString()).isEqualTo("150.0000");
        assertThat(compared.get("difference").get("notInPlan").asString()).isEqualTo("0.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("100.0000");
        assertColumnAddsUp(compared.get("real"));
        assertColumnAddsUp(compared.get("scenario"));
        assertColumnAddsUp(compared.get("difference"));
    }

    private static void spend(ApiClient owner, UUID envelope, String amount) {
        ApiResponse entry =
                owner.post(
                        "/api/envelopes/" + envelope + "/entries",
                        "{\"amount\":\"%s\",\"date\":\"%s\"}".formatted(amount, now().atDay(1)));
        assertThat(entry.status()).as(entry.body()).isEqualTo(201);
    }

    /** {@code committed} is its six parts and {@code income − committed = left}, to the cent. */
    private static void assertColumnAddsUp(JsonNode column) {
        java.math.BigDecimal parts = java.math.BigDecimal.ZERO;
        for (String part :
                new String[] {
                    "billsExcludingDebts",
                    "envelopesAllocated",
                    "debtPayments",
                    "goalsSetAside",
                    "overPlan",
                    "notInPlan"
                }) {
            parts = parts.add(new java.math.BigDecimal(column.get(part).asString()));
        }
        java.math.BigDecimal committed =
                new java.math.BigDecimal(column.get("committed").asString());
        assertThat(committed).isEqualByComparingTo(parts);
        assertThat(new java.math.BigDecimal(column.get("income").asString()).subtract(committed))
                .isEqualByComparingTo(new java.math.BigDecimal(column.get("left").asString()));
    }

    @Test
    void a_new_envelope_in_a_month_lowers_what_is_left_in_that_month() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Holiday");
        change(
                owner,
                scenario,
                "ADD",
                "ENVELOPE",
                null,
                "{\"name\":\"Holiday\",\"month\":\"%s\",\"amount\":\"250.00\"}"
                        .formatted(now().plusMonths(2)));

        assertThat(difference(owner, scenario, now().plusMonths(2))).isEqualTo("-250.0000");
        assertThat(difference(owner, scenario, now().plusMonths(3))).isEqualTo("0.0000");
    }

    @Test
    void a_debt_extra_is_committed_money_and_comes_off_what_is_left() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Pay the card off early");
        change(owner, scenario, "EDIT", "DEBT_PLAN", null, "{\"extraAmount\":\"200.00\"}");

        JsonNode compared = comparison(owner, scenario, now().plusMonths(1));

        assertThat(compared.get("difference").get("debtPayments").asString()).isEqualTo("200.0000");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("-200.0000");
        assertThat(compared.get("debtPlanExtra").get("real").asString()).isEqualTo("0.0000");
        assertThat(compared.get("debtPlanExtra").get("scenario").asString()).isEqualTo("200.0000");
        assertThat(compared.get("debtPlanExtra").get("mark").asString()).isEqualTo("EDITED");
        assertThat(compared.get("debtPlanExtra").get("needsLook").asBoolean()).isFalse();
    }

    @Test
    void a_bill_that_changed_in_the_real_plan_since_is_still_applied_and_says_so() {
        ApiClient owner = seedHousehold().owner();
        Plan plan = seedPlan(owner);
        UUID scenario = scenario(owner, "Rent up");
        change(owner, scenario, "EDIT", "BILL", plan.rent(), "{\"expectedAmount\":\"1500.00\"}");
        long version =
                owner.get("/api/bills/" + plan.rent() + "?period=" + now()).numberField("version");
        assertThat(
                        owner.patch(
                                        "/api/bills/" + plan.rent(),
                                        "{\"name\":\"Rent (flat)\",\"version\":%d}"
                                                .formatted(version))
                                .status())
                .isEqualTo(200);

        JsonNode compared = comparison(owner, scenario, now().plusMonths(1));

        assertThat(compared.get("changes").get(0).get("status").asString())
                .isEqualTo("TARGET_CHANGED");
        assertThat(compared.get("difference").get("left").asString()).isEqualTo("-600.0000");
        // The line says what the change list says (#91), and stays editable: still EDITED.
        JsonNode rent = line(compared.get("bills"), "Rent (flat)");
        assertThat(rent.get("mark").asString()).isEqualTo("EDITED");
        assertThat(rent.get("needsLook").asBoolean()).isTrue();
        assertThat(line(compared.get("income"), "Salary").get("needsLook").asBoolean()).isFalse();
    }

    @Test
    void a_month_with_no_debt_paid_off_before_it_carries_no_note() {
        ApiClient owner = seedHousehold().owner();
        seedPlan(owner);
        UUID scenario = scenario(owner, "Nothing changed");

        // Neither debt clears within two years at its minimum; DebtPayoffMonthsIT has the note.
        assertThat(comparison(owner, scenario, now()).get("note").isNull()).isTrue();
        assertThat(comparison(owner, scenario, now().plusMonths(1)).get("note").isNull()).isTrue();
        assertThat(comparison(owner, scenario, now().plusMonths(24)).get("note").isNull()).isTrue();
    }

    @Test
    void with_no_month_the_comparison_is_next_month() {
        ApiClient owner = seedHousehold().owner();
        UUID scenario = scenario(owner, "Nothing changed");

        JsonNode compared = ok(owner.get("/api/scenarios/" + scenario + "/comparison"));

        assertThat(compared.get("month").asString()).isEqualTo(now().plusMonths(1).toString());
    }

    private String difference(ApiClient client, UUID scenario, YearMonth month) {
        return comparison(client, scenario, month).get("difference").get("left").asString();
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
