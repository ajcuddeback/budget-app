package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Bills and income every few months (#210, bills-and-income.md, "Every few months"), and an
 * irregular bill listed until it is paid: projected in its own months only, counted there and
 * nowhere else, marked paid or received with the account moving (rule 13), and refused when the
 * schedule does not make sense.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EveryFewMonthsIT extends PlannerTestBase {

    /** The first due month, far enough ahead that nothing in it has passed. */
    private static YearMonth first() {
        return now().plusMonths(3);
    }

    private static LocalDate firstDue() {
        return first().atDay(10);
    }

    private static String quarterly() {
        return everyMonths(3, firstDue());
    }

    private static String everyMonths(int months, LocalDate from) {
        return "{\"kind\":\"EVERY_N_MONTHS\",\"everyMonths\":%d,\"anchorDate\":\"%s\"}"
                .formatted(months, from);
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ---------------------------------------------------------------------------------- bills

    @Test
    void a_bill_every_three_months_is_due_in_its_months_and_listed_in_the_others() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();

        UUID water = bill(owner, "Water", "120.00", quarterly());

        JsonNode read = ok(owner.get("/api/bills/" + water + "?period=" + first()));
        assertThat(read.get("schedule").get("kind").asString()).isEqualTo("EVERY_N_MONTHS");
        assertThat(read.get("schedule").get("everyMonths").asInt()).isEqualTo(3);
        assertThat(read.get("schedule").get("anchorDate").asString())
                .isEqualTo(firstDue().toString());
        assertThat(dueDates(owner, "Water", first())).containsExactly(firstDue().toString());
        assertThat(dueDates(owner, "Water", first().plusMonths(3)))
                .containsExactly(first().plusMonths(3).atDay(10).toString());
        assertThat(dueDates(owner, "Water", first().plusMonths(6)))
                .containsExactly(first().plusMonths(6).atDay(10).toString());
        // Listed, with nothing due, in the months between and before the first.
        assertThat(dueDates(owner, "Water", first().plusMonths(1))).isEmpty();
        assertThat(dueDates(owner, "Water", first().plusMonths(2))).isEmpty();
        assertThat(dueDates(owner, "Water", first().minusMonths(3))).isEmpty();
    }

    @Test
    void it_counts_in_the_bills_and_whats_left_of_a_due_month_and_not_of_the_others() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        BigDecimal due = left(owner, first());
        BigDecimal between = left(owner, first().plusMonths(1));
        BigDecimal outstanding = outstanding(owner, first());

        bill(owner, "Water", "120.00", quarterly());

        assertThat(left(owner, first())).isEqualByComparingTo(due.subtract(bd("120")));
        assertThat(outstanding(owner, first())).isEqualByComparingTo(outstanding.add(bd("120")));
        assertThat(left(owner, first().plusMonths(1))).isEqualByComparingTo(between);
        assertThat(outstanding(owner, first().plusMonths(1)))
                .isEqualByComparingTo(outstanding(owner, first().plusMonths(2)));
    }

    @Test
    void marking_a_due_date_paid_moves_the_account_and_another_date_is_a_404() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        BigDecimal start = accountBalance(owner, checking);
        UUID water = billPaidFrom(owner, "Water", "120.00", quarterly(), checking);

        ApiResponse paid =
                owner.put(
                        "/api/bills/" + water + "/occurrences/" + firstDue(),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.body()).contains("\"recordedTransaction\":true");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(start.subtract(bd("120")));

        ApiResponse between =
                owner.put(
                        "/api/bills/" + water + "/occurrences/" + first().plusMonths(1).atDay(10),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));
        assertThat(between.status()).isEqualTo(404);

        ApiResponse undone = owner.delete("/api/bills/" + water + "/occurrences/" + firstDue());
        assertThat(undone.status()).isEqualTo(204);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(start);
    }

    @Test
    void an_edit_moves_it_to_every_six_months_and_an_older_phones_rename_leaves_it() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "120.00", quarterly());

        ApiResponse moved =
                owner.patch(
                        "/api/bills/" + water,
                        "{\"version\":0,\"schedule\":%s}".formatted(everyMonths(6, firstDue())));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(dueDates(owner, "Water", first().plusMonths(3))).isEmpty();
        assertThat(dueDates(owner, "Water", first().plusMonths(6))).hasSize(1);

        // An older phone sends only what it edits, and never a schedule it cannot read.
        long version = json(moved).get("version").asLong();
        ApiResponse renamed =
                owner.patch(
                        "/api/bills/" + water,
                        "{\"version\":%d,\"name\":\"Water and sewer\"}".formatted(version));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(json(renamed).get("schedule").get("kind").asString())
                .isEqualTo("EVERY_N_MONTHS");
        assertThat(json(renamed).get("schedule").get("everyMonths").asInt()).isEqualTo(6);

        // And back to monthly: the count goes with the old schedule.
        ApiResponse monthly =
                owner.patch(
                        "/api/bills/" + water,
                        "{\"version\":%d,\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":10}}"
                                .formatted(json(renamed).get("version").asLong()));
        assertThat(monthly.status()).as(monthly.body()).isEqualTo(200);
        assertThat(json(monthly).get("schedule").has("everyMonths")).isFalse();
    }

    @Test
    void a_schedule_that_does_not_make_sense_is_refused_naming_the_field() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        String from = firstDue().toString();

        assertRefused(
                createBill(owner, "{\"kind\":\"EVERY_N_MONTHS\",\"anchorDate\":\"" + from + "\"}"),
                "everyMonths");
        assertRefused(
                createBill(owner, "{\"kind\":\"EVERY_N_MONTHS\",\"everyMonths\":3}"), "anchorDate");
        assertThat(createBill(owner, everyMonths(1, firstDue())).status()).isEqualTo(400);
        assertThat(createBill(owner, everyMonths(12, firstDue())).status()).isEqualTo(400);
        assertRefused(
                createBill(
                        owner,
                        "{\"kind\":\"EVERY_N_MONTHS\",\"everyMonths\":3,\"anchorDate\":\""
                                + from
                                + "\",\"dayOfMonth\":10}"),
                "dayOfMonth");
        assertRefused(
                createBill(owner, "{\"kind\":\"MONTHLY\",\"dayOfMonth\":10,\"everyMonths\":3}"),
                "everyMonths");
        assertRefused(
                createIncome(owner, "{\"kind\":\"IRREGULAR\",\"everyMonths\":3}"), "everyMonths");
        assertThat(createBill(owner, quarterly()).status()).isEqualTo(201);
        assertThat(createIncome(owner, quarterly()).status()).isEqualTo(201);
    }

    // --------------------------------------------------------------------------------- income

    @Test
    void income_every_six_months_arrives_in_its_months_and_receiving_it_moves_the_account() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);
        BigDecimal start = accountBalance(owner, savings);
        BigDecimal incomeBefore = income(owner, first());
        BigDecimal incomeBetween = income(owner, first().plusMonths(3));

        UUID dividend =
                created(
                        owner.post(
                                "/api/income",
                                "{\"name\":\"Dividend\",\"amount\":\"50.00\",\"schedule\":%s,"
                                                .formatted(everyMonths(6, firstDue()))
                                        + "\"accountId\":\""
                                        + savings
                                        + "\"}"),
                        "income every six months");

        assertThat(income(owner, first())).isEqualByComparingTo(incomeBefore.add(bd("50")));
        assertThat(income(owner, first().plusMonths(3))).isEqualByComparingTo(incomeBetween);
        JsonNode read = ok(owner.get("/api/income/" + dividend + "?period=" + first()));
        assertThat(read.get("schedule").get("everyMonths").asInt()).isEqualTo(6);
        assertThat(read.get("paychecks")).hasSize(1);

        ApiResponse received =
                owner.put(
                        "/api/income/" + dividend + "/paychecks/" + firstDue(),
                        "{\"recordDeposit\":true}");
        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(start.add(bd("50")));

        ApiResponse edited =
                owner.patch(
                        "/api/income/" + dividend,
                        "{\"version\":%d,\"schedule\":%s}"
                                .formatted(
                                        ok(owner.get("/api/income/" + dividend))
                                                .get("version")
                                                .asLong(),
                                        everyMonths(4, firstDue())));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(json(edited).get("schedule").get("everyMonths").asInt()).isEqualTo(4);
    }

    // ---------------------------------------------------------------------------------- debts

    @Test
    void a_debt_paid_by_a_quarterly_bill_counts_its_minimum_in_the_months_the_bill_skips() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        BigDecimal due = left(owner, first());
        BigDecimal between = left(owner, first().plusMonths(1));
        UUID bill = bill(owner, "Loan bill", "300.00", quarterly());

        UUID debt = createDebt(owner, "Loan", "5000.00", "5.000", "100.00", bill);

        assertThat(ok(owner.get("/api/debts/" + debt)).get("billId").asString())
                .isEqualTo(bill.toString());
        // In a due month the bill carries the minimum, as a yearly bill does in its month.
        assertThat(left(owner, first())).isEqualByComparingTo(due.subtract(bd("300")));
        // In a month the bill skips, the debt's own minimum counts.
        assertThat(left(owner, first().plusMonths(1)))
                .isEqualByComparingTo(between.subtract(bd("100")));
    }

    // -------------------------------------------------------------------------------- planner

    @Test
    void a_scenario_can_add_a_bill_every_three_months() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID scenario = scenario(owner, "Water bill");
        change(
                owner,
                scenario,
                "ADD",
                "BILL",
                null,
                "{\"name\":\"Water\",\"expectedAmount\":\"120.00\",\"schedule\":%s}"
                        .formatted(quarterly()));

        assertThat(
                        bd(
                                comparison(owner, scenario, first())
                                        .get("difference")
                                        .get("left")
                                        .asString()))
                .isEqualByComparingTo(bd("-120"));
        assertThat(
                        bd(
                                comparison(owner, scenario, first().plusMonths(1))
                                        .get("difference")
                                        .get("left")
                                        .asString()))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    // ------------------------------------------------------------------------------ irregular

    @Test
    void
            an_irregular_bill_is_listed_counts_nothing_until_paid_then_counts_once_and_moves_the_account() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        BigDecimal start = accountBalance(owner, checking);
        BigDecimal before = left(owner, first());
        BigDecimal outstanding = outstanding(owner, first());

        UUID vet = billPaidFrom(owner, "Vet", "0.00", "{\"kind\":\"IRREGULAR\"}", checking);

        JsonNode listed = billNamed(json(owner.get("/api/bills?period=" + first())), "Vet");
        assertThat(listed).as("listed in a month it has no date in").isNotNull();
        assertThat(listed.get("occurrences")).isEmpty();
        assertThat(left(owner, first())).isEqualByComparingTo(before);
        assertThat(outstanding(owner, first())).isEqualByComparingTo(outstanding);

        LocalDate visit = first().atDay(5);
        ApiResponse paid =
                owner.put(
                        "/api/bills/" + vet + "/occurrences/" + visit,
                        "{\"status\":\"PAID\",\"actualAmount\":\"84.50\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(checking));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(accountBalance(owner, checking))
                .isEqualByComparingTo(start.subtract(bd("84.50")));
        assertThat(left(owner, first())).isEqualByComparingTo(before.subtract(bd("84.50")));
        assertThat(outstanding(owner, first())).isEqualByComparingTo(outstanding);
        JsonNode once = billNamed(json(owner.get("/api/bills?period=" + first())), "Vet");
        assertThat(once.get("occurrences")).hasSize(1);
        assertThat(once.get("occurrences").get(0).get("status").asString()).isEqualTo("PAID");

        ApiResponse undone = owner.delete("/api/bills/" + vet + "/occurrences/" + visit);
        assertThat(undone.status()).isEqualTo(204);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(start);
        assertThat(left(owner, first())).isEqualByComparingTo(before);
    }

    // ----------------------------------------------------------------------------- boundaries

    @Test
    void a_viewer_reads_it_and_changes_nothing() {
        Household household = seedHousehold();
        UUID water = bill(household.owner(), "Water", "120.00", quarterly());
        ApiClient viewer = household.viewer();

        assertThat(viewer.get("/api/bills?period=" + first()).status()).isEqualTo(200);
        assertThat(createBill(viewer, quarterly()).status()).isEqualTo(403);
        assertThat(createIncome(viewer, quarterly()).status()).isEqualTo(403);
        assertThat(
                        viewer.patch(
                                        "/api/bills/" + water,
                                        "{\"version\":0,\"schedule\":%s}"
                                                .formatted(everyMonths(6, firstDue())))
                                .status())
                .isEqualTo(403);
        assertThat(
                        viewer.put(
                                        "/api/bills/" + water + "/occurrences/" + firstDue(),
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(403);
    }

    @Test
    void another_households_items_every_few_months_are_a_404() {
        Household household = seedHousehold();
        UUID[] theirs = seedASecondHousehold();
        ApiClient owner = household.owner();

        assertThat(owner.get("/api/income/" + theirs[0] + "?period=" + first()).status())
                .isEqualTo(404);
        assertThat(owner.get("/api/bills/" + theirs[1] + "?period=" + first()).status())
                .isEqualTo(404);
        assertThat(
                        owner.patch(
                                        "/api/bills/" + theirs[1],
                                        "{\"version\":0,\"schedule\":%s}"
                                                .formatted(everyMonths(6, firstDue())))
                                .status())
                .isEqualTo(404);
        assertThat(
                        owner.put(
                                        "/api/bills/" + theirs[1] + "/occurrences/" + firstDue(),
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        owner.put("/api/income/" + theirs[0] + "/paychecks/" + firstDue(), "{}")
                                .status())
                .isEqualTo(404);
        assertThat(billNamed(json(owner.get("/api/bills?period=" + first())), "Theirs")).isNull();
    }

    // ------------------------------------------------------------------------------- internals

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal left(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("left").asString());
    }

    private static BigDecimal outstanding(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("billsOutstanding").asString());
    }

    private static BigDecimal income(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("income").asString());
    }

    private static java.util.List<String> dueDates(ApiClient client, String name, YearMonth month) {
        JsonNode bill = billNamed(json(client.get("/api/bills?period=" + month)), name);
        assertThat(bill).as(name + " listed in " + month).isNotNull();
        java.util.List<String> dates = new java.util.ArrayList<>();
        for (JsonNode occurrence : bill.get("occurrences")) {
            dates.add(occurrence.get("dueDate").asString());
        }
        return dates;
    }

    private static void assertRefused(ApiResponse response, String field) {
        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(response.body()).contains("validation-failed").contains(field);
    }

    private static ApiResponse createIncome(ApiClient client, String schedule) {
        return client.post(
                "/api/income",
                "{\"name\":\"Dividend\",\"amount\":\"50.00\",\"schedule\":%s}".formatted(schedule));
    }

    private static ApiResponse createBill(ApiClient client, String schedule) {
        return client.post(
                "/api/bills",
                "{\"name\":\"Water\",\"expectedAmount\":\"120.00\",\"schedule\":%s}"
                        .formatted(schedule));
    }

    private static UUID billPaidFrom(
            ApiClient client, String name, String amount, String schedule, UUID account) {
        return created(
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s,\"paidFromAccountId\":\"%s\"}"
                                .formatted(name, amount, schedule, account)),
                "a bill paid from an account");
    }

    private static JsonNode billNamed(JsonNode page, String name) {
        for (JsonNode bill : page.get("content")) {
            if (name.equals(bill.get("name").asString())) {
                return bill;
            }
        }
        return null;
    }

    private UUID[] seedASecondHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Hopper', 'USD')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO income_sources (id, household_id, name, amount,"
                                            + " schedule, anchor_date, every_months) VALUES (?, ?,"
                                            + " 'Theirs', 900.0000, 'EVERY_N_MONTHS', ?, 3)",
                                    source,
                                    household,
                                    firstDue());
                            jdbc.update(
                                    "INSERT INTO income_terms (id, household_id, income_source_id,"
                                            + " pay_kind, amount) VALUES (gen_random_uuid(), ?, ?,"
                                            + " 'FIXED', 900.0000)",
                                    household,
                                    source);
                            jdbc.update(
                                    "INSERT INTO bills (id, household_id, name, expected_amount,"
                                            + " schedule, anchor_date, every_months) VALUES (?, ?,"
                                            + " 'Theirs', 90.0000, 'EVERY_N_MONTHS', ?, 3)",
                                    bill,
                                    household,
                                    firstDue());
                            jdbc.update(
                                    "INSERT INTO bill_terms (id, household_id, bill_id,"
                                            + " expected_amount, amount_varies) VALUES"
                                            + " (gen_random_uuid(), ?, ?, 90.0000, false)",
                                    household,
                                    bill);
                        });
        return new UUID[] {source, bill};
    }
}
