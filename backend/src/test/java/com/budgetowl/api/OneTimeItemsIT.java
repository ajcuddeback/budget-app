package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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
 * A one-time income source and a one-time bill (#104, bills-and-income.md): one date, projected in
 * its own month only, counted once, and marked received or paid like any other, with the account
 * balance moving (rule 13) and Undo removing only what was recorded.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OneTimeItemsIT extends PlannerTestBase {

    private static final YearMonth MONTH = NOW.plusMonths(3);
    private static final String DATE = MONTH.atDay(12).toString();
    private static final String ONE_TIME =
            "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"" + DATE + "\"}";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // --------------------------------------------------------------------------------- income

    @Test
    void a_one_time_income_counts_in_its_month_and_moves_whats_left_there_alone() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        BigDecimal before = left(owner, MONTH);
        BigDecimal beforeNext = left(owner, MONTH.plusMonths(1));
        BigDecimal beforePrevious = left(owner, MONTH.minusMonths(1));
        BigDecimal incomeBefore = incomeOf(owner, MONTH);

        UUID bonus = oneTimeIncome(owner, "Bonus", "1500.00", null);

        assertThat(incomeOf(owner, MONTH)).isEqualByComparingTo(incomeBefore.add(bd("1500")));
        assertThat(left(owner, MONTH)).isEqualByComparingTo(before.add(bd("1500")));
        assertThat(left(owner, MONTH.plusMonths(1))).isEqualByComparingTo(beforeNext);
        assertThat(left(owner, MONTH.minusMonths(1))).isEqualByComparingTo(beforePrevious);

        JsonNode inMonth = json(owner.get("/api/income?period=" + MONTH));
        assertThat(sourceNamed(inMonth, "Bonus").get("paychecks")).hasSize(1);
        assertThat(sourceNamed(inMonth, "Bonus").get("schedule").get("kind").asString())
                .isEqualTo("ONE_TIME");
        assertThat(sourceNamed(inMonth, "Bonus").get("schedule").get("anchorDate").asString())
                .isEqualTo(DATE);
        assertThat(
                        sourceNamed(
                                json(owner.get("/api/income?period=" + MONTH.plusMonths(1))),
                                "Bonus"))
                .as("after its month it is in no month's list")
                .isNull();
        assertThat(owner.get("/api/income/" + bonus + "?period=" + MONTH).status()).isEqualTo(200);
    }

    @Test
    void marking_it_received_moves_the_account_and_undo_puts_it_back() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        String start = balanceOf(owner, checking);
        UUID bonus = oneTimeIncome(owner, "Bonus", "1500.00", checking);

        ApiResponse received =
                owner.put(
                        "/api/income/" + bonus + "/paychecks/" + DATE, "{\"recordDeposit\":true}");

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(received.body()).contains("\"recordedTransaction\":true");
        assertThat(bd(balanceOf(owner, checking))).isEqualByComparingTo(bd(start).add(bd("1500")));

        ApiResponse undone = owner.delete("/api/income/" + bonus + "/paychecks/" + DATE);

        assertThat(undone.status()).isEqualTo(204);
        assertThat(balanceOf(owner, checking)).isEqualTo(start);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE account_id = ?"
                                        + " AND amount = 1500",
                                Long.class,
                                checking))
                .isZero();
    }

    @Test
    void a_phone_on_a_bearer_token_receives_it_the_same() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        UUID checking = createAccount(phone, "Checking", null);
        String start = balanceOf(phone, checking);
        UUID bonus = oneTimeIncome(phone, "Bonus", "250.00", checking);

        assertThat(
                        phone.put(
                                        "/api/income/" + bonus + "/paychecks/" + DATE,
                                        "{\"recordDeposit\":true}")
                                .status())
                .isEqualTo(200);

        assertThat(bd(balanceOf(phone, checking))).isEqualByComparingTo(bd(start).add(bd("250")));
    }

    @Test
    void a_date_that_is_not_its_own_has_no_paycheck() {
        Household household = seedHousehold();
        UUID bonus = oneTimeIncome(household.owner(), "Bonus", "1500.00", null);

        ApiResponse wrongDay =
                household
                        .owner()
                        .put("/api/income/" + bonus + "/paychecks/" + MONTH.atDay(13), "{}");
        ApiResponse nextMonth =
                household
                        .owner()
                        .put(
                                "/api/income/"
                                        + bonus
                                        + "/paychecks/"
                                        + MONTH.plusMonths(1).atDay(12),
                                "{}");

        assertThat(wrongDay.status()).isEqualTo(404);
        assertThat(nextMonth.status()).isEqualTo(404);
    }

    @Test
    void a_one_time_income_needs_its_date_and_nothing_else_and_is_not_hourly() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();

        assertThat(createIncome(owner, "{\"kind\":\"ONE_TIME\"}").status()).isEqualTo(400);
        assertThat(
                        createIncome(
                                        owner,
                                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\""
                                                + DATE
                                                + "\",\"dayOfMonth\":3}")
                                .status())
                .isEqualTo(400);
        assertThat(
                        createIncome(owner, "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"0001-01-01\"}")
                                .status())
                .isEqualTo(400);
        ApiResponse hourly =
                owner.post(
                        "/api/income",
                        "{\"name\":\"Gig\",\"payKind\":\"HOURLY\",\"hourlyRate\":\"20\","
                                + "\"minHours\":\"5\",\"maxHours\":\"10\",\"schedule\":%s}"
                                        .formatted(ONE_TIME));
        assertThat(hourly.status()).isEqualTo(400);
    }

    @Test
    void a_start_date_never_hides_a_one_time_income() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/income",
                                "{\"name\":\"Refund\",\"amount\":\"90.00\",\"schedule\":%s,\"startDate\":\"%s\"}"
                                        .formatted(ONE_TIME, MONTH.plusMonths(2).atDay(1)));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(
                        sourceNamed(
                                        json(household.owner().get("/api/income?period=" + MONTH)),
                                        "Refund")
                                .get("paychecks"))
                .hasSize(1);
    }

    // ---------------------------------------------------------------------------------- bills

    @Test
    void a_one_time_bill_counts_in_its_month_only_and_paying_it_moves_the_account() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        String start = balanceOf(owner, checking);
        BigDecimal before = left(owner, MONTH);
        BigDecimal beforeNext = left(owner, MONTH.plusMonths(1));

        UUID registration = oneTimeBill(owner, "Car registration", "180.00", checking);

        assertThat(left(owner, MONTH)).isEqualByComparingTo(before.subtract(bd("180")));
        assertThat(left(owner, MONTH.plusMonths(1))).isEqualByComparingTo(beforeNext);
        JsonNode inMonth = json(owner.get("/api/bills?period=" + MONTH));
        assertThat(billNamed(inMonth, "Car registration").get("occurrences")).hasSize(1);
        assertThat(
                        billNamed(
                                json(owner.get("/api/bills?period=" + MONTH.plusMonths(1))),
                                "Car registration"))
                .as("after its month it is in no month's list")
                .isNull();

        ApiResponse paid =
                owner.put(
                        "/api/bills/" + registration + "/occurrences/" + DATE,
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(bd(balanceOf(owner, checking)))
                .isEqualByComparingTo(bd(start).subtract(bd("180")));

        ApiResponse undone = owner.delete("/api/bills/" + registration + "/occurrences/" + DATE);

        assertThat(undone.status()).isEqualTo(204);
        assertThat(balanceOf(owner, checking)).isEqualTo(start);
    }

    @Test
    void a_one_time_bill_needs_its_date_and_is_refused_a_weekday() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();

        assertThat(createBill(owner, "{\"kind\":\"ONE_TIME\"}").status()).isEqualTo(400);
        assertThat(
                        createBill(
                                        owner,
                                        "{\"kind\":\"ONE_TIME\",\"anchorDate\":\""
                                                + DATE
                                                + "\",\"dayOfWeek\":\"MONDAY\"}")
                                .status())
                .isEqualTo(400);
        assertThat(createBill(owner, ONE_TIME).status()).isEqualTo(201);
    }

    @Test
    void renaming_a_one_time_bill_leaves_its_date_as_an_older_phone_would() {
        Household household = seedHousehold();
        UUID vet = oneTimeBill(household.owner(), "Vet", "300.00", null);

        // An older phone sends only what it edits, and never a schedule it cannot read.
        ApiResponse renamed =
                household
                        .owner()
                        .patch("/api/bills/" + vet, "{\"version\":0,\"name\":\"Vet visit\"}");

        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(renamed.body()).contains("\"kind\":\"ONE_TIME\"").contains(DATE);
    }

    // ----------------------------------------------------------------------------- boundaries

    @Test
    void a_viewer_reads_a_one_time_item_and_changes_nothing() {
        Household household = seedHousehold();
        UUID bonus = oneTimeIncome(household.owner(), "Bonus", "1500.00", null);
        UUID vet = oneTimeBill(household.owner(), "Vet", "300.00", null);

        assertThat(household.viewer().get("/api/income?period=" + MONTH).status()).isEqualTo(200);
        assertThat(createIncome(household.viewer(), ONE_TIME).status()).isEqualTo(403);
        assertThat(createBill(household.viewer(), ONE_TIME).status()).isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .put("/api/income/" + bonus + "/paychecks/" + DATE, "{}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .put(
                                        "/api/bills/" + vet + "/occurrences/" + DATE,
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .delete("/api/income/" + bonus + "/paychecks/" + DATE)
                                .status())
                .isEqualTo(403);
    }

    @Test
    void another_households_one_time_items_are_a_404() {
        Household household = seedHousehold();
        UUID[] theirs = seedASecondHouseholdWithOneTimeItems();

        assertThat(household.owner().get("/api/income/" + theirs[0] + "?period=" + MONTH).status())
                .isEqualTo(404);
        assertThat(household.owner().get("/api/bills/" + theirs[1] + "?period=" + MONTH).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .put("/api/income/" + theirs[0] + "/paychecks/" + DATE, "{}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .put(
                                        "/api/bills/" + theirs[1] + "/occurrences/" + DATE,
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .delete("/api/income/" + theirs[0] + "/paychecks/" + DATE)
                                .status())
                .isEqualTo(404);
        assertThat(
                        sourceNamed(
                                json(household.owner().get("/api/income?period=" + MONTH)),
                                "Theirs"))
                .isNull();
    }

    // ---------------------------------------------------------------------------------- planner

    @Test
    void a_scenario_can_add_a_one_time_bonus_and_a_one_time_bill_to_a_month() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID scenario = scenario(owner, "Bonus and a repair");
        change(
                owner,
                scenario,
                "ADD",
                "INCOME",
                null,
                "{\"name\":\"Bonus\",\"amount\":\"1000.00\",\"schedule\":%s}".formatted(ONE_TIME));
        change(
                owner,
                scenario,
                "ADD",
                "BILL",
                null,
                "{\"name\":\"Repair\",\"expectedAmount\":\"400.00\",\"schedule\":%s}"
                        .formatted(ONE_TIME));

        JsonNode inMonth = comparison(owner, scenario, MONTH);
        JsonNode elsewhere = comparison(owner, scenario, MONTH.plusMonths(1));

        assertThat(bd(inMonth.get("difference").get("left").asString()))
                .isEqualByComparingTo(bd("600"));
        assertThat(bd(elsewhere.get("difference").get("left").asString()))
                .isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(sourceNamed(json(owner.get("/api/income?period=" + MONTH)), "Bonus"))
                .as("a scenario writes nothing real")
                .isNull();
    }

    // ------------------------------------------------------------------------------- internals

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal left(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("left").asString());
    }

    private static BigDecimal incomeOf(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("income").asString());
    }

    private static String balanceOf(ApiClient client, UUID accountId) {
        return client.get("/api/accounts/" + accountId).stringField("balance");
    }

    private static ApiResponse createIncome(ApiClient client, String schedule) {
        return client.post(
                "/api/income",
                "{\"name\":\"Bonus\",\"amount\":\"100.00\",\"schedule\":%s}".formatted(schedule));
    }

    private static ApiResponse createBill(ApiClient client, String schedule) {
        return client.post(
                "/api/bills",
                "{\"name\":\"Repair\",\"expectedAmount\":\"100.00\",\"schedule\":%s}"
                        .formatted(schedule));
    }

    private static UUID oneTimeIncome(ApiClient client, String name, String amount, UUID account) {
        return created(
                client.post(
                        "/api/income",
                        "{\"name\":\"%s\",\"amount\":\"%s\",\"schedule\":%s,\"accountId\":%s}"
                                .formatted(
                                        name,
                                        amount,
                                        ONE_TIME,
                                        account == null ? "null" : "\"" + account + "\"")),
                "a one-time income");
    }

    private static UUID oneTimeBill(ApiClient client, String name, String amount, UUID account) {
        return created(
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s%s}"
                                .formatted(
                                        name,
                                        amount,
                                        ONE_TIME,
                                        account == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + account + "\"")),
                "a one-time bill");
    }

    private static JsonNode sourceNamed(JsonNode page, String name) {
        for (JsonNode source : page.get("content")) {
            if (name.equals(source.get("name").asString())) {
                return source;
            }
        }
        return null;
    }

    private static JsonNode billNamed(JsonNode page, String name) {
        return sourceNamed(page, name);
    }

    private UUID[] seedASecondHouseholdWithOneTimeItems() {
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
                                            + " schedule, anchor_date) VALUES (?, ?, 'Theirs',"
                                            + " 900.0000, 'ONE_TIME', ?::date)",
                                    source,
                                    household,
                                    DATE);
                            jdbc.update(
                                    "INSERT INTO income_terms (id, household_id, income_source_id,"
                                            + " pay_kind, amount) VALUES (gen_random_uuid(), ?, ?,"
                                            + " 'FIXED', 900.0000)",
                                    household,
                                    source);
                            jdbc.update(
                                    "INSERT INTO bills (id, household_id, name, expected_amount,"
                                            + " schedule, anchor_date) VALUES (?, ?, 'Theirs',"
                                            + " 90.0000, 'ONE_TIME', ?::date)",
                                    bill,
                                    household,
                                    DATE);
                        });
        return new UUID[] {source, bill};
    }
}
