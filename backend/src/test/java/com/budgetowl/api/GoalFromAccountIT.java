package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Money-flow step 3: a goal's money set aside <b>From</b> an account, and a transfer that <b>Counts
 * toward a goal</b> (docs/features/money-flow.md). One movement, recorded once, undone as one.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GoalFromAccountIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth now() {
        return YearMonth.from(today());
    }

    @Test
    void from_another_account_records_one_transfer_into_the_goals_account_linked_to_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse set = setAside(household.owner(), goal, "250.00", checking);

        assertThat(set.status()).isEqualTo(201);
        assertThat(set.body()).contains("\"recordedTransaction\":true");
        assertThat(set.stringField("fromAccountName")).isEqualTo("Checking");
        assertThat(transactions()).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM transactions WHERE id = ?::uuid",
                                java.math.BigDecimal.class,
                                set.stringField("transactionId")))
                .as("linked to the leg that arrived")
                .isEqualByComparingTo("250.00");
        ApiResponse ledger = household.owner().get("/api/transactions?accountId=" + savings);
        assertThat(ledger.body())
                .contains("\"goal\":{\"goalId\":\"" + goal + "\",\"name\":\"Emergency fund\"");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("250.0000");
    }

    @Test
    void from_the_goals_own_account_is_an_earmark_and_records_nothing_else() {
        Household household = seedHousehold();
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse set = setAside(household.owner(), goal, "250.00", savings);

        assertThat(set.status()).isEqualTo(201);
        assertThat(set.body())
                .contains("\"transactionId\":null")
                .contains("\"recordedTransaction\":false");
        assertThat(transactions()).isZero();
    }

    @Test
    void setting_aside_from_another_account_moves_the_money_into_the_goals_account() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse set = setAside(household.owner(), goal, "30.00", checking);

        assertThat(set.status()).as(set.body()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("70.00");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("130.00");
    }

    @Test
    void removing_a_set_aside_puts_both_balances_back() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        String contribution =
                setAside(household.owner(), goal, "30.00", checking).stringField("id");

        ApiResponse removed =
                household.owner().delete("/api/goals/" + goal + "/contributions/" + contribution);

        assertThat(removed.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.00");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.00");
    }

    @Test
    void an_earmark_in_the_goals_own_account_moves_no_balance_either_way() {
        Household household = seedHousehold();
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        String contribution = setAside(household.owner(), goal, "30.00", savings).stringField("id");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.00");

        household.owner().delete("/api/goals/" + goal + "/contributions/" + contribution);

        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.00");
    }

    @Test
    void removing_a_contribution_merely_linked_to_a_transfer_leaves_the_transfer_and_balances() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        transfer(household.owner(), checking, savings, "80.00", null);
        String linked =
                contributionTo(household.owner(), goal, "80.00", leg("amount > 0"))
                        .stringField("id");

        ApiResponse removed =
                household.owner().delete("/api/goals/" + goal + "/contributions/" + linked);

        assertThat(removed.status()).isEqualTo(204);
        assertThat(transactions()).isEqualTo(2);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("20.00");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("180.00");
    }

    @Test
    void from_is_refused_where_it_cannot_mean_a_movement() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID euros = account(household.owner(), "Euros", "EUR");
        UUID kept = goalKeptIn(household.owner(), savings);
        UUID loose = goal(household.owner(), "Holiday", null);

        assertThat(reason(setAside(household.owner(), loose, "10.00", checking)))
                .isEqualTo("goal-not-kept-in-an-account");
        assertThat(reason(setAside(household.owner(), kept, "-10.00", checking)))
                .isEqualTo("withdrawal");
        assertThat(reason(setAside(household.owner(), kept, "10.00", euros)))
                .isEqualTo("currency-mismatch");
        assertThat(transactions()).isZero();
        assertThat(contributions()).isZero();
    }

    @Test
    void removing_the_contribution_removes_its_transfer() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        String contribution =
                setAside(household.owner(), goal, "250.00", checking).stringField("id");

        ApiResponse removed =
                household.owner().delete("/api/goals/" + goal + "/contributions/" + contribution);

        assertThat(removed.status()).isEqualTo(204);
        assertThat(transactions()).isZero();
        assertThat(contributions()).isZero();
    }

    @Test
    void undoing_the_transfer_removes_the_contribution_it_recorded() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        setAside(household.owner(), goal, "250.00", checking);

        ApiResponse undone = household.owner().delete("/api/transfers/" + transferGroup());

        assertThat(undone.status()).isEqualTo(204);
        assertThat(contributions()).isZero();
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("0.0000");
    }

    @Test
    void a_contribution_merely_linked_to_a_transfer_outlives_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        transfer(household.owner(), checking, savings, "80.00", null);
        String arrived =
                jdbc.queryForObject(
                        "SELECT id::text FROM transactions WHERE amount > 0", String.class);
        household
                .owner()
                .post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"80.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                .formatted(today(), arrived));

        household.owner().delete("/api/transfers/" + transferGroup());

        assertThat(contributions()).isEqualTo(1);
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("80.0000");
    }

    @Test
    void a_transfer_counted_toward_one_goal_cannot_be_linked_to_another_by_its_other_leg() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID first = goalKeptIn(household.owner(), savings);
        UUID second = goal(household.owner(), "Holiday", null);
        transfer(household.owner(), checking, savings, "120.00", first);
        UUID left = leg("amount < 0");
        String other = contributionTo(household.owner(), second, "40.00", null).stringField("id");

        ApiResponse linked = contributionTo(household.owner(), second, "120.00", left);
        ApiResponse corrected =
                household
                        .owner()
                        .patch(
                                "/api/goals/" + second + "/contributions/" + other,
                                "{\"transactionId\":\"%s\",\"version\":%d}"
                                        .formatted(left, contributionVersion(other)));

        for (ApiResponse refused : java.util.List.of(linked, corrected)) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("conflict");
        }
        assertThat(household.owner().get("/api/goals/" + second).stringField("saved"))
                .isEqualTo("40.0000");
        assertThat(household.owner().delete("/api/transfers/" + transferGroup()).status())
                .isEqualTo(204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM goal_contributions"
                                        + " WHERE transaction_id IS NULL AND amount = 120",
                                Long.class))
                .as("undoing the transfer leaves no contribution of it behind")
                .isZero();
        assertThat(contributions()).isEqualTo(1);
    }

    @Test
    void a_leg_linked_by_hand_keeps_the_other_leg_out_of_every_other_goal() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID first = goalKeptIn(household.owner(), savings);
        UUID second = goal(household.owner(), "Holiday", null);
        transfer(household.owner(), checking, savings, "80.00", null);
        assertThat(contributionTo(household.owner(), first, "80.00", leg("amount > 0")).status())
                .isEqualTo(201);

        ApiResponse refused = contributionTo(household.owner(), second, "80.00", leg("amount < 0"));

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(contributions()).isEqualTo(1);
    }

    @Test
    void two_rows_that_each_count_toward_a_goal_cannot_be_paired_into_one_transfer() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID first = goalKeptIn(household.owner(), savings);
        UUID second = goal(household.owner(), "Holiday", null);
        UUID out =
                createTransaction(household.owner(), checking, today().toString(), "-60.00", null);
        UUID in = createTransaction(household.owner(), savings, today().toString(), "60.00", null);
        contributionTo(household.owner(), first, "60.00", in);
        // From 0.12.0 no goal may link money out that is not a transfer (ADR-0093, D9), so the
        // second link is one made before that, as an upgraded instance can still hold.
        assertThat(contributionTo(household.owner(), second, "60.00", out).status()).isEqualTo(400);
        jdbc.update(
                "INSERT INTO goal_contributions (id, household_id, goal_id, contributed_on, period,"
                        + " amount, transaction_id, recorded_transaction, provenance)"
                        + " SELECT gen_random_uuid(), household_id, id, ?, ?, 60, ?, false,"
                        + " 'USER_LOGGED' FROM goals WHERE id = ?",
                today(),
                today().withDayOfMonth(1),
                out,
                second);

        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + out + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(in, version(out), version(in)));

        assertThat(paired.status()).as(paired.body()).isEqualTo(409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void changing_the_transfer_moves_the_contribution_and_it_is_not_changed_directly() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        ApiResponse set = setAside(household.owner(), goal, "250.00", checking);
        UUID group = transferGroup();
        long version = household.owner().get("/api/transfers/" + group).numberField("version");

        household
                .owner()
                .patch(
                        "/api/transfers/" + group,
                        "{\"amount\":\"300.00\",\"version\":%d}".formatted(version));
        ApiResponse direct =
                household
                        .owner()
                        .patch(
                                "/api/goals/" + goal + "/contributions/" + set.stringField("id"),
                                "{\"amount\":\"1.00\",\"version\":%d}"
                                        .formatted(contributionVersion(set.stringField("id"))));

        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("300.0000");
        assertThat(direct.status()).isEqualTo(409);
    }

    @Test
    void splitting_the_transfer_leaves_the_contribution_linked_and_no_longer_owning_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        String contribution =
                setAside(household.owner(), goal, "250.00", checking).stringField("id");
        UUID group = transferGroup();
        long version = household.owner().get("/api/transfers/" + group).numberField("version");

        household
                .owner()
                .post("/api/transfers/" + group + "/split", "{\"version\":%d}".formatted(version));
        household.owner().delete("/api/goals/" + goal + "/contributions/" + contribution);

        assertThat(transactions()).as("the rows were ordinary by then").isEqualTo(2);
    }

    @Test
    void a_transfer_that_counts_toward_a_goal_records_what_arrived() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse moved = transfer(household.owner(), checking, savings, "120.00", goal);

        assertThat(moved.status()).isEqualTo(201);
        ApiResponse history = household.owner().get("/api/goals/" + goal + "/contributions");
        assertThat(history.body())
                .contains("\"amount\":\"120.0000\"")
                .contains("\"recordedTransaction\":true")
                .contains("\"fromAccountName\":\"Checking\"");
        assertThat(contributions()).isEqualTo(1);
    }

    @Test
    void a_goal_in_another_currency_from_where_the_money_arrives_is_refused() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID euroGoal =
                goal(household.owner(), "Lisbon", account(household.owner(), "Euros", "EUR"));

        ApiResponse refused = transfer(household.owner(), checking, savings, "120.00", euroGoal);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"goalId\"").contains("currency-mismatch");
        assertThat(transactions()).isZero();
    }

    @Test
    void whats_left_counts_money_set_aside_from_an_account_once() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        household
                .owner()
                .put(
                        "/api/goals/" + goal + "/contribution-plan/" + now(),
                        "{\"monthlyAmount\":\"110.00\",\"version\":%d}"
                                .formatted(
                                        household
                                                .owner()
                                                .get("/api/goals/" + goal)
                                                .numberField("version")));
        String before = summary(household.owner()).stringField("left");

        setAside(household.owner(), goal, "50.00", checking);
        ApiResponse planned = summary(household.owner());
        transfer(household.owner(), checking, savings, "150.00", goal);
        ApiResponse topped = summary(household.owner());

        assertThat(planned.stringField("goalsSetAside")).isEqualTo("110.0000");
        assertThat(planned.stringField("left")).isEqualTo(before);
        assertThat(topped.stringField("goalsSetAside"))
                .as("max(plan, recorded): the transfer itself is neither income nor spending")
                .isEqualTo("200.0000");
    }

    @Test
    void a_viewer_can_do_neither() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse setAside = setAside(household.viewer(), goal, "10.00", checking);
        ApiResponse counted = transfer(household.viewer(), checking, savings, "10.00", goal);
        ApiResponse unknown =
                transfer(household.viewer(), checking, savings, "10.00", UUID.randomUUID());

        for (ApiResponse refused : java.util.List.of(setAside, counted, unknown)) {
            assertThat(refused.status()).isEqualTo(403);
            assertThat(refused.stringField("code")).isEqualTo("read-only-role");
        }
        assertThat(transactions()).isZero();
    }

    // ------------------------------------------------------------------------------- fixtures

    private UUID goalKeptIn(ApiClient client, UUID account) {
        return goal(client, "Emergency fund", account);
    }

    private UUID goal(ApiClient client, String name, UUID account) {
        ApiResponse created =
                client.post(
                        "/api/goals",
                        account == null
                                ? "{\"name\":\"%s\",\"targetAmount\":\"6000\"}".formatted(name)
                                : "{\"name\":\"%s\",\"targetAmount\":\"6000\",\"accountId\":\"%s\"}"
                                        .formatted(name, account));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID account(ApiClient client, String name, String currency) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"SAVINGS","currency":"%s","openingBalance":"0.00"}
                        """
                                .formatted(name, currency));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse setAside(ApiClient client, UUID goal, String amount, UUID from) {
        return client.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\",\"fromAccountId\":\"%s\"}"
                        .formatted(amount, today(), from));
    }

    private static ApiResponse transfer(
            ApiClient client, UUID from, UUID to, String amount, UUID goal) {
        return client.post(
                "/api/transfers",
                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\"%s}"
                        .formatted(
                                from,
                                to,
                                today(),
                                amount,
                                goal == null ? "" : ",\"goalId\":\"" + goal + "\""));
    }

    private static ApiResponse summary(ApiClient client) {
        return client.get("/api/periods/" + now() + "/summary");
    }

    private static String reason(ApiResponse refused) {
        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"fromAccountId\"");
        return refused.stringField("reason");
    }

    private long transactions() {
        return jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);
    }

    private long contributions() {
        return jdbc.queryForObject("SELECT count(*) FROM goal_contributions", Long.class);
    }

    private UUID transferGroup() {
        return jdbc.queryForObject(
                "SELECT DISTINCT transfer_group_id FROM transactions", UUID.class);
    }

    private static ApiResponse contributionTo(
            ApiClient client, UUID goal, String amount, UUID transaction) {
        return client.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\"%s}"
                        .formatted(
                                amount,
                                today(),
                                transaction == null
                                        ? ""
                                        : ",\"transactionId\":\"" + transaction + "\""));
    }

    /** The one transaction matching {@code condition}: a transfer's leaving or arriving leg. */
    private UUID leg(String condition) {
        return jdbc.queryForObject("SELECT id FROM transactions WHERE " + condition, UUID.class);
    }

    private long version(UUID transaction) {
        return jdbc.queryForObject(
                "SELECT version FROM transactions WHERE id = ?", Long.class, transaction);
    }

    private long contributionVersion(String id) {
        return jdbc.queryForObject(
                "SELECT version FROM goal_contributions WHERE id = ?::uuid", Long.class, id);
    }
}
