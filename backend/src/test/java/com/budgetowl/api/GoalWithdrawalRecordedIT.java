package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Taking money out of a goal can put it into an account (ADR-0045, #89): the mirror of a
 * contribution's <b>From</b> (V44). A transfer out of the account the goal is kept in, a money-in
 * transaction for a goal kept in none, nothing more for the goal's own account.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"GoalService#removeContribution(UUID, UUID, UUID)"},
        writers = {com.budgetowl.goal.service.GoalService.class})
class GoalWithdrawalRecordedIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ recording

    @Test
    void a_withdrawal_into_another_account_is_a_transfer_out_of_the_goals_account() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        setAside(household.owner(), goal, "300.00", savings);

        ApiResponse taken = withdraw(household.owner(), goal, "-100.00", checking);

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(taken.body()).contains("\"recordedTransaction\":true");
        assertThat(taken.stringField("intoAccountName")).isEqualTo("Checking");
        assertThat(taken.body()).contains("\"fromAccountId\":null");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("200.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("0.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM transactions WHERE id = ?::uuid",
                                BigDecimal.class,
                                taken.stringField("transactionId")))
                .as("linked to the leg that left the goal's account")
                .isEqualByComparingTo("-100.00");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("200.0000");
        // The history says where it went.
        assertThat(household.owner().get("/api/goals/" + goal + "/contributions").body())
                .contains("\"intoAccountName\":\"Checking\"");
    }

    @Test
    void a_withdrawal_from_a_goal_kept_in_no_account_is_a_money_in_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);

        ApiResponse taken = withdraw(household.owner(), goal, "-120.00", checking);

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(taken.body()).contains("\"recordedTransaction\":true");
        assertThat(taken.stringField("intoAccountName")).isEqualTo("Checking");
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("220.0000");
        var row =
                jdbc.queryForMap(
                        "SELECT account_id, amount, transfer_group_id, status FROM transactions");
        assertThat(row.get("account_id")).isEqualTo(checking);
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("120.00");
        assertThat(row.get("transfer_group_id")).isNull();
        assertThat(row.get("status")).isEqualTo("CLEARED");
        assertThat(transactions()).isEqualTo(1);
    }

    @Test
    void into_the_goals_own_account_is_a_release_and_records_nothing_else() {
        Household household = seedHousehold();
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse taken = withdraw(household.owner(), goal, "-50.00", savings);

        assertThat(taken.status()).isEqualTo(201);
        assertThat(taken.body())
                .contains("\"transactionId\":null")
                .contains("\"recordedTransaction\":false");
        assertThat(transactions()).isZero();
    }

    @Test
    void a_phone_withdrawing_over_a_bearer_token_records_it_the_same() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(withdraw(phone, goal, "-20.00", checking).status()).isEqualTo(201);

        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("120.0000");
    }

    @Test
    void the_older_request_shape_records_no_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);

        ApiResponse taken =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"-100.00\",\"date\":\"%s\"}".formatted(today()));

        assertThat(taken.status()).isEqualTo(201);
        assertThat(taken.body()).contains("\"recordedTransaction\":false");
        assertThat(transactions()).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    // --------------------------------------------------------------------------------- undo

    @Test
    void removing_the_withdrawal_removes_the_transfer_or_the_deposit_it_recorded() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID kept = goalKeptIn(household.owner(), savings);
        UUID loose = goal(household.owner(), "Holiday", null);
        String viaTransfer =
                withdraw(household.owner(), kept, "-100.00", checking).stringField("id");
        String viaDeposit =
                withdraw(household.owner(), loose, "-40.00", checking).stringField("id");
        assertThat(transactions()).isEqualTo(3);

        assertThat(
                        household
                                .owner()
                                .delete("/api/goals/" + kept + "/contributions/" + viaTransfer)
                                .status())
                .isEqualTo(204);
        assertThat(
                        household
                                .owner()
                                .delete("/api/goals/" + loose + "/contributions/" + viaDeposit)
                                .status())
                .isEqualTo(204);

        assertThat(transactions()).isZero();
        assertThat(contributions()).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_release_into_the_goals_own_account_moves_no_balance() {
        Household household = seedHousehold();
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        ApiResponse taken = withdraw(household.owner(), goal, "-50.00", savings);

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("100.00");
    }

    @Test
    void removing_a_withdrawal_that_only_linked_a_deposit_leaves_the_balance_it_made() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        UUID typed =
                createTransaction(household.owner(), checking, today().toString(), "75.00", null);
        String linked =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"-75.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), typed))
                        .stringField("id");

        ApiResponse removed =
                household.owner().delete("/api/goals/" + goal + "/contributions/" + linked);

        assertThat(removed.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("175.00");
    }

    @Test
    void removing_a_withdrawal_that_only_linked_a_transaction_keeps_it() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        UUID typed =
                createTransaction(household.owner(), checking, today().toString(), "75.00", null);
        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"-75.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), typed));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/goals/"
                                                + goal
                                                + "/contributions/"
                                                + linked.stringField("id"))
                                .status())
                .isEqualTo(204);

        assertThat(transactions()).isEqualTo(1);
    }

    @Test
    void undoing_the_transfer_removes_the_withdrawal_and_editing_it_moves_the_withdrawal() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        setAside(household.owner(), goal, "300.00", savings);
        withdraw(household.owner(), goal, "-100.00", checking);
        UUID group =
                jdbc.queryForObject(
                        "SELECT DISTINCT transfer_group_id FROM transactions", UUID.class);
        long version = household.owner().get("/api/transfers/" + group).numberField("version");

        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/transfers/" + group,
                                        "{\"amount\":\"150.00\",\"version\":%d}".formatted(version))
                                .status())
                .isEqualTo(200);
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .as("the withdrawal follows the transfer it recorded")
                .isEqualTo("150.0000");

        assertThat(household.owner().delete("/api/transfers/" + group).status()).isEqualTo(204);
        assertThat(contributions()).as("only the set-aside is left").isEqualTo(1);
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("300.0000");
    }

    @Test
    void deleting_the_recorded_deposit_from_the_ledger_leaves_the_withdrawal_standing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);
        ApiResponse taken = withdraw(household.owner(), goal, "-100.00", checking);

        assertThat(
                        household
                                .owner()
                                .delete("/api/transactions/" + taken.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        assertThat(contributions()).isEqualTo(2);
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("200.0000");
        // And it can still be removed.
        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/goals/"
                                                + goal
                                                + "/contributions/"
                                                + taken.stringField("id"))
                                .status())
                .isEqualTo(204);
    }

    @Test
    void removing_a_withdrawal_is_refused_while_the_bank_has_a_say_in_its_deposit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);
        String id = withdraw(household.owner(), goal, "-100.00", checking).stringField("id");
        String path = "/api/goals/" + goal + "/contributions/" + id;

        jdbc.update("UPDATE transactions SET status = 'RECONCILED'");
        ApiResponse reconciled = household.owner().delete(path);
        assertThat(reconciled.status()).isEqualTo(409);
        assertThat(reconciled.body()).contains("goal-contribution-transaction-linked");
        jdbc.update("UPDATE transactions SET status = 'CLEARED', external_id = 'bank-line-1'");
        ApiResponse matched = household.owner().delete(path);
        assertThat(matched.status()).isEqualTo(409);
        assertThat(matched.body()).contains("goal-contribution-transaction-linked");

        assertThat(transactions()).isEqualTo(1);
        assertThat(contributions()).isEqualTo(2);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("200.0000");
        jdbc.update("UPDATE transactions SET external_id = NULL");
        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(transactions()).isZero();
    }

    @Test
    void removing_a_withdrawal_is_refused_while_the_bank_has_a_say_in_its_transfer() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        setAside(household.owner(), goal, "300.00", savings);
        String id = withdraw(household.owner(), goal, "-100.00", checking).stringField("id");
        String path = "/api/goals/" + goal + "/contributions/" + id;

        jdbc.update(
                "UPDATE transactions SET status = 'RECONCILED' WHERE amount > 0"
                        + " AND transfer_group_id IS NOT NULL");
        ApiResponse reconciled = household.owner().delete(path);
        assertThat(reconciled.status()).isEqualTo(409);
        assertThat(reconciled.body()).contains("goal-contribution-transaction-linked");
        jdbc.update("UPDATE transactions SET status = 'CLEARED'");
        jdbc.update(
                "UPDATE transactions SET external_id = 'bank-line-1' WHERE amount < 0"
                        + " AND transfer_group_id IS NOT NULL");
        ApiResponse matched = household.owner().delete(path);
        assertThat(matched.status()).isEqualTo(409);
        assertThat(matched.body()).contains("goal-contribution-transaction-linked");

        assertThat(transactions()).isEqualTo(2);
        assertThat(contributions()).isEqualTo(2);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("200.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("0.0000");
        jdbc.update("UPDATE transactions SET external_id = NULL");
        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    // ------------------------------------------------------------------------------- refusals

    @Test
    void into_is_refused_where_it_cannot_mean_a_movement() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID archived = createAccount(household.owner(), "Old", "3333");
        UUID euros = account(household.owner(), "Euros", "EUR");
        UUID goal = goal(household.owner(), "Holiday", null);
        assertThat(household.owner().post("/api/accounts/" + archived + "/archive", null).status())
                .isEqualTo(200);

        ApiResponse setAsideInto = withdraw(household.owner(), goal, "10.00", checking);
        ApiResponse both =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"-10.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), checking, checking));
        ApiResponse currency = withdraw(household.owner(), goal, "-10.00", euros);
        ApiResponse archivedRefusal = withdraw(household.owner(), goal, "-10.00", archived);
        UUID typed =
                createTransaction(household.owner(), checking, today().toString(), "10.00", null);
        ApiResponse linkedAndInto =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"-10.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), checking, typed));

        assertThat(setAsideInto.status()).isEqualTo(400);
        assertThat(setAsideInto.body()).contains("not-a-withdrawal");
        assertThat(both.status()).isEqualTo(400);
        assertThat(both.body()).contains("one-or-the-other");
        assertThat(currency.status()).isEqualTo(400);
        assertThat(currency.body()).contains("currency-mismatch");
        assertThat(archivedRefusal.status()).isEqualTo(409);
        assertThat(archivedRefusal.stringField("code")).isEqualTo("account-archived");
        assertThat(linkedAndInto.status()).isEqualTo(400);
        assertThat(contributions()).isZero();
        assertThat(transactions()).isEqualTo(1);
    }

    @Test
    void a_viewer_cannot_withdraw_into_an_account_and_a_missing_csrf_token_is_refused() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        String body =
                "{\"amount\":\"-10.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\"}"
                        .formatted(today(), checking);

        ApiResponse viewer = household.viewer().post("/api/goals/" + goal + "/contributions", body);
        ApiResponse noToken =
                household
                        .owner()
                        .withoutCsrfToken()
                        .post("/api/goals/" + goal + "/contributions", body);

        assertThat(viewer.status()).isEqualTo(403);
        assertThat(viewer.stringField("code")).isEqualTo("read-only-role");
        assertThat(noToken.status()).isEqualTo(403);
        assertThat(noToken.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(transactions()).isZero();
        assertThat(contributions()).isZero();
    }

    @Test
    void another_households_account_is_a_404_never_a_403() {
        Household household = seedHousehold();
        UUID goal = goal(household.owner(), "Holiday", null);
        UUID theirs = seedASecondHouseholdsAccount();

        ApiResponse refused = withdraw(household.owner(), goal, "-10.00", theirs);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertThat(contributions()).isZero();
        assertThat(transactions()).as("only theirs, if any").isZero();
    }

    @Test
    void another_households_contribution_cannot_be_removed_and_a_viewer_is_refused() {
        Household household = seedHousehold();
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID theirHousehold = UUID.randomUUID();
        UUID theirGoal = UUID.randomUUID();
        UUID theirContribution = UUID.randomUUID();
        UUID theirOwner = UUID.randomUUID();
        // The household and its owner in one transaction: a household may not exist without one.
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    theirOwner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    theirHousehold);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    theirHousehold,
                                    theirOwner);
                            jdbc.update(
                                    "INSERT INTO goals (id, household_id, name, currency,"
                                            + " target_amount) VALUES (?, ?, 'Theirs', 'GBP', 10)",
                                    theirGoal,
                                    theirHousehold);
                            jdbc.update(
                                    "INSERT INTO goal_contributions (id, household_id, goal_id,"
                                            + " contributed_on, period, amount) VALUES (?, ?, ?,"
                                            + " current_date, date_trunc('month', current_date), 5)",
                                    theirContribution,
                                    theirHousehold,
                                    theirGoal);
                        });
        String path = "/api/goals/" + theirGoal + "/contributions/" + theirContribution;

        assertThat(household.owner().delete(path).status()).isEqualTo(404);
        assertThat(household.viewer().delete(path).status()).isEqualTo(403);

        assertThat(contributions()).isEqualTo(1);
    }

    // --------------------------------------------------------------------------------- linking

    @Test
    void a_transaction_a_withdrawal_recorded_cannot_be_attached_or_paired_elsewhere() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", "1111");
        UUID savings = createAccount(owner, "Savings", "2222");
        UUID goal = goal(owner, "Holiday", null);
        contribute(owner, goal, "300.00", null);
        String deposit = withdraw(owner, goal, "-100.00", checking).stringField("transactionId");
        UUID visa = createDebt(owner, "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse envelope =
                owner.post(
                        "/api/envelopes",
                        "{\"name\":\"Groceries\",\"period\":\"2026-08\",\"amount\":\"400.00\"}");
        UUID out = createTransaction(owner, savings, today().toString(), "-100.00", null);

        List<ApiResponse> refusals =
                List.of(
                        owner.post(
                                "/api/debts/" + visa + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), deposit)),
                        owner.post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(deposit)),
                        owner.post(
                                "/api/transactions/" + deposit + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                out,
                                                owner.get("/api/transactions/" + deposit)
                                                        .numberField("version"),
                                                owner.get("/api/transactions/" + out)
                                                        .numberField("version"))));

        for (ApiResponse refused : refusals) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("transaction-recorded-by-goal");
        }
        assertThat(count("debt_payments")).isZero();
    }

    // ---------------------------------------------------------------------------------- races

    @Test
    void two_withdrawals_submitted_at_once_each_record_exactly_one_transaction() throws Exception {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);
        setAside(household.owner(), goal, "300.00", savings);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return withdraw(client, goal, "-50.00", checking);
                            }));
        }
        start.countDown();
        for (Future<ApiResponse> result : results) {
            assertThat(result.get(60, TimeUnit.SECONDS).status()).isEqualTo(201);
        }
        pool.shutdown();

        assertThat(contributions()).isEqualTo(3);
        assertThat(transactions()).isEqualTo(4);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("200.0000");
    }

    @Test
    void a_double_delete_of_one_withdrawal_removes_it_once() throws Exception {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);
        String id = withdraw(household.owner(), goal, "-100.00", checking).stringField("id");
        String path = "/api/goals/" + goal + "/contributions/" + id;

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return client.delete(path);
                            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> result : results) {
            statuses.add(result.get(60, TimeUnit.SECONDS).status());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(204, 404);
        assertThat(transactions()).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
    }

    // ---------------------------------------------------------------------------------- import

    @Test
    void an_import_of_a_statement_with_the_money_offers_the_deposit_as_the_same_one() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "2211");
        UUID goal = goal(household.owner(), "Holiday", null);
        contribute(household.owner(), goal, "300.00", null);
        UUID deposit =
                UUID.fromString(
                        withdraw(household.owner(), goal, "-120.00", checking)
                                .stringField("transactionId"));
        jdbc.update("UPDATE transactions SET date = DATE '2026-08-20' WHERE id = ?", deposit);

        ApiResponse previewed =
                preview(
                        household.owner(),
                        checking,
                        "CSV",
                        utf8("Date,Payee,Reference,Amount\n21/08/2026,TRANSFER IN,R1,120.00\n"),
                        CSV_OPTIONS);

        assertThat(previewed.status()).as(previewed.body()).isEqualTo(200);
        JsonNode attention = JSON.readTree(previewed.body()).get("attention").get(0);
        assertThat(attention.get("kind").asString()).isEqualTo("SUSPECTED_DUPLICATE");
        assertThat(attention.get("likelyMatch").get("transactionId").asString())
                .isEqualTo(deposit.toString());
    }

    // ---------------------------------------------------------------------------------- helpers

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

    private static ApiResponse withdraw(ApiClient client, UUID goal, String amount, UUID into) {
        return client.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\",\"intoAccountId\":\"%s\"}"
                        .formatted(amount, today(), into));
    }

    private static ApiResponse setAside(ApiClient client, UUID goal, String amount, UUID from) {
        return client.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\",\"fromAccountId\":\"%s\"}"
                        .formatted(amount, today(), from));
    }

    private static void contribute(ApiClient client, UUID goal, String amount, UUID from) {
        ApiResponse set =
                client.post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"%s\",\"date\":\"%s\"}".formatted(amount, today()));
        assertThat(set.status()).as(set.body()).isEqualTo(201);
    }

    private long transactions() {
        return count("transactions");
    }

    private long contributions() {
        return count("goal_contributions");
    }

    private UUID seedASecondHouseholdsAccount() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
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
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Grace''s current',"
                                            + " 'CHECKING', 'GBP', 0.0000)",
                                    account,
                                    household);
                        });
        return account;
    }
}
