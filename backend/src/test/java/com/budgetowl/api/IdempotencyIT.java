package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.idempotency.service.IdempotencyKey;
import com.budgetowl.idempotency.service.IdempotencyPurge;
import com.budgetowl.idempotency.service.IdempotencyService;
import com.budgetowl.idempotency.service.IdempotencyService.Proceed;
import com.budgetowl.idempotency.service.IdempotencyService.Replay;
import com.budgetowl.idempotency.service.RequestFingerprint;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code Idempotency-Key} (ADR-0063, #55): the mechanism, exercised through {@code POST
 * /api/transactions}. What each money-recording endpoint does with it is {@link
 * IdempotencyFamiliesIT}.
 *
 * <p>Every test that retries asserts the account balance, not only the response: the point is that
 * the money moved once (CLAUDE.md non-negotiable 13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotencyIT extends ApiTestBase {

    private static final String DATE = "2026-08-03";
    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private DataSource database;
    @Autowired private IdempotencyService idempotency;
    @Autowired private IdempotencyPurge purge;
    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ the retry

    @Test
    void a_retry_with_the_same_key_returns_the_first_answer_and_the_balance_moves_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(), "POST", "/api/transactions", spend(current, "20.00"));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("idempotency_keys")).isEqualTo(1);
    }

    @Test
    void a_third_and_fourth_retry_are_replays_too() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");

        ApiResponse first = Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        for (int retry = 0; retry < 3; retry++) {
            ApiResponse again =
                    Retry.send(household.owner(), "POST", "/api/transactions", body, key);
            assertThat(again.body()).isEqualTo(first.body());
            assertThat(again.header(Retry.REPLAYED)).contains("true");
        }

        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
    }

    @Test
    void the_replay_is_the_first_answer_even_after_the_record_has_since_changed() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        ApiResponse first = Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        household.owner().delete("/api/transactions/" + first.stringField("id"));

        ApiResponse again = Retry.send(household.owner(), "POST", "/api/transactions", body, key);

        assertThat(again.status()).isEqualTo(201);
        assertThat(again.body()).isEqualTo(first.body());
        assertThat(count("transactions"))
                .as("a replay writes nothing, even where the first write has been undone")
                .isZero();
    }

    @Test
    void a_phone_on_a_bearer_token_is_retry_safe_in_the_same_way() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        Retry.twice(phone, "POST", "/api/transactions", spend(current, "20.00"));

        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_key_sent_over_one_transport_is_replayed_over_the_other_for_the_same_user() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        String key = Retry.newKey();
        String body = spend(current, "20.00");

        ApiResponse first = Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        ApiResponse again = Retry.send(phone, "POST", "/api/transactions", body, key);

        assertThat(again.body()).isEqualTo(first.body());
        assertThat(again.header(Retry.REPLAYED)).contains("true");
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
    }

    // ------------------------------------------------------------------------------ the refusals

    @Test
    void the_same_key_with_a_different_body_is_a_422_and_writes_nothing() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        Retry.send(household.owner(), "POST", "/api/transactions", spend(current, "20.00"), key);

        ApiResponse reused =
                Retry.send(
                        household.owner(),
                        "POST",
                        "/api/transactions",
                        spend(current, "30.00"),
                        key);

        assertThat(reused.status()).isEqualTo(422);
        assertThat(reused.header("Content-Type"))
                .hasValueSatisfying(
                        type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(reused.body()).contains("idempotency-key-reused");
        assertThat(reused.header(Retry.REPLAYED)).isEmpty();
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void the_same_key_on_a_different_route_is_a_422() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        String key = Retry.newKey();
        Retry.send(household.owner(), "POST", "/api/transactions", spend(current, "20.00"), key);

        ApiResponse reused =
                Retry.send(
                        household.owner(),
                        "POST",
                        "/api/transfers",
                        """
                        {"fromAccountId":"%s","toAccountId":"%s","date":"%s","amount":"20.00"}
                        """
                                .formatted(current, savings, DATE),
                        key);

        assertThat(reused.status()).isEqualTo(422);
        assertThat(reused.body()).contains("idempotency-key-reused");
        assertThat(count("transactions")).as("no transfer was written").isEqualTo(1);
    }

    @Test
    void a_body_whose_keys_are_in_another_order_is_still_the_same_request() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        Retry.send(
                household.owner(),
                "POST",
                "/api/transactions",
                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-20.00\"}"
                        .formatted(current, DATE),
                key);

        ApiResponse again =
                Retry.send(
                        household.owner(),
                        "POST",
                        "/api/transactions",
                        "{ \"amount\":\"-20.00\", \"date\":\"%s\", \"accountId\":\"%s\" }"
                                .formatted(DATE, current),
                        key);

        assertThat(again.status()).isEqualTo(201);
        assertThat(again.header(Retry.REPLAYED)).contains("true");
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
    }

    @Test
    void a_malformed_key_is_a_400_and_writes_nothing() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        List<String> malformed =
                List.of(
                        "short",
                        "has a space in it",
                        "semi;colon-in-it",
                        "x".repeat(129),
                        "é".repeat(10));

        for (String key : malformed) {
            ApiResponse refused =
                    Retry.send(
                            household.owner(),
                            "POST",
                            "/api/transactions",
                            spend(current, "20.00"),
                            key);

            assertThat(refused.status()).as(key).isEqualTo(400);
            assertThat(refused.body()).as(key).contains("idempotency-key-invalid");
            assertThat(refused.body()).as("the value is not echoed").doesNotContain(key);
        }
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        assertThat(count("idempotency_keys")).isZero();
    }

    @Test
    void a_body_over_the_limit_is_a_413_and_writes_nothing() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String huge =
                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-1.00\",\"note\":\"%s\"}"
                        .formatted(current, DATE, "n".repeat(300_000));

        ApiResponse refused =
                Retry.send(household.owner(), "POST", "/api/transactions", huge, Retry.newKey());

        assertThat(refused.status()).isEqualTo(413);
        assertThat(refused.body()).contains("idempotency-body-too-large");
        assertThat(count("transactions")).isZero();
    }

    // ------------------------------------------------------------------------------ the scope

    @Test
    void another_user_sending_the_same_key_is_not_matched() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");

        ApiResponse ada = Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        ApiResponse grace = Retry.send(household.member(), "POST", "/api/transactions", body, key);

        assertThat(ada.status()).isEqualTo(201);
        assertThat(grace.status()).isEqualTo(201);
        assertThat(grace.header(Retry.REPLAYED)).isEmpty();
        assertThat(grace.stringField("id")).isNotEqualTo(ada.stringField("id"));
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("60.0000");
        assertThat(count("idempotency_keys")).isEqualTo(2);
    }

    @Test
    void another_households_identical_key_does_not_match() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID theirUser = seedAnotherHousehold();
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        String fingerprint =
                RequestFingerprint.of(
                        "POST",
                        "/api/transactions",
                        Map.of(),
                        Map.of(),
                        body.getBytes(StandardCharsets.UTF_8));

        // The same key and the very same request, as a member of the other household: not found.
        var theirs = idempotency.begin(theirUser, new IdempotencyKey(key), fingerprint);

        assertThat(theirs).isInstanceOf(Proceed.class);
        idempotency.abort(((Proceed) theirs).claim());
        // And the household that sent it still gets its replay.
        var ours = idempotency.begin(userIdOf(OWNER_EMAIL), new IdempotencyKey(key), fingerprint);
        assertThat(ours).isInstanceOf(Replay.class);
    }

    @Test
    void a_viewer_is_refused_with_a_403_before_anything_is_stored() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);

        ApiResponse refused =
                Retry.send(
                        household.viewer(),
                        "POST",
                        "/api/transactions",
                        spend(current, "20.00"),
                        Retry.newKey());

        assertThat(refused.status()).isEqualTo(403);
        assertThat(count("idempotency_keys")).isZero();
        assertThat(count("transactions")).isZero();
    }

    @Test
    void an_unauthenticated_request_is_a_401_whatever_it_carries() {
        seedHousehold();
        UUID anyAccount = UUID.randomUUID();

        ApiResponse refused =
                Retry.send(
                        browser(),
                        "POST",
                        "/api/transactions",
                        spend(anyAccount, "20.00"),
                        Retry.newKey());

        assertThat(refused.status()).isEqualTo(401);
        assertThat(count("idempotency_keys")).isZero();
    }

    @Test
    void a_session_request_without_its_csrf_token_is_still_refused_with_a_key() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);

        ApiResponse refused =
                Retry.send(
                        household.owner().withoutCsrfToken(),
                        "POST",
                        "/api/transactions",
                        spend(current, "20.00"),
                        Retry.newKey());

        assertThat(refused.status()).isEqualTo(403);
        assertThat(count("idempotency_keys")).isZero();
        assertThat(count("transactions")).isZero();
    }

    // ------------------------------------------------------------------------------ failures

    @Test
    void a_failed_write_leaves_no_key_so_the_retry_runs_fresh_and_writes_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        household.owner().post("/api/accounts/" + current + "/archive", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");

        ApiResponse failed = Retry.send(household.owner(), "POST", "/api/transactions", body, key);

        assertThat(failed.status()).isEqualTo(409);
        assertThat(count("idempotency_keys"))
                .as("the key rolled back with the write that failed")
                .isZero();
        household.owner().post("/api/accounts/" + current + "/unarchive", null);

        ApiResponse retried = Retry.send(household.owner(), "POST", "/api/transactions", body, key);

        assertThat(retried.status()).isEqualTo(201);
        assertThat(retried.header(Retry.REPLAYED)).as("it ran, it was not replayed").isEmpty();
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("idempotency_keys")).isEqualTo(1);
    }

    @Test
    void a_request_that_fails_validation_stores_nothing() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);

        ApiResponse invalid =
                Retry.send(
                        household.owner(),
                        "POST",
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"not money\"}"
                                .formatted(current, DATE),
                        Retry.newKey());

        assertThat(invalid.status()).isEqualTo(400);
        assertThat(count("idempotency_keys")).isZero();
    }

    // ------------------------------------------------------------------------------ concurrency

    @Test
    void two_threads_sending_the_same_key_write_once() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        ApiClient first = signIn(OWNER_EMAIL, OWNER_SECRET);
        ApiClient second = signIn(OWNER_EMAIL, OWNER_SECRET);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 8; round++) {
                String key = Retry.newKey();
                String body = spend(current, "1.00");
                CountDownLatch start = new CountDownLatch(1);
                Future<ApiResponse> one = pool.submit(() -> raced(start, first, body, key));
                Future<ApiResponse> two = pool.submit(() -> raced(start, second, body, key));
                start.countDown();

                ApiResponse a = one.get(30, TimeUnit.SECONDS);
                ApiResponse b = two.get(30, TimeUnit.SECONDS);

                assertThat(a.status()).as(a.body()).isEqualTo(201);
                assertThat(b.status()).as(b.body()).isEqualTo(201);
                assertThat(a.body()).as("both are told the same thing").isEqualTo(b.body());
                assertThat(count("transactions")).as("round " + round).isEqualTo(round + 1);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("92.0000");
    }

    @Test
    void a_duplicate_waits_for_the_first_request_to_commit_and_then_replays_it() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = database.getConnection()) {
            // The first request, part way through: its key row is inserted and its transaction is
            // open. It is the request the duplicate must wait for.
            first.setAutoCommit(false);
            insertKey(first, key, body, "{\"from\":\"the first request\"}");

            Future<ApiResponse> duplicate =
                    pool.submit(
                            () ->
                                    Retry.send(
                                            household.owner(),
                                            "POST",
                                            "/api/transactions",
                                            body,
                                            key));
            awaitABackendBlockedBy(first);
            assertThat(duplicate.isDone()).as("it is waiting on the unique index").isFalse();
            first.commit();

            ApiResponse replayed = duplicate.get(30, TimeUnit.SECONDS);
            assertThat(replayed.status()).isEqualTo(201);
            assertThat(replayed.body()).isEqualTo("{\"from\":\"the first request\"}");
            assertThat(replayed.header(Retry.REPLAYED)).contains("true");
            assertThat(count("transactions")).as("the duplicate wrote nothing").isZero();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void a_duplicate_runs_fresh_when_the_first_request_rolls_back() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = database.getConnection()) {
            first.setAutoCommit(false);
            insertKey(first, key, body, "{\"from\":\"the first request\"}");

            Future<ApiResponse> duplicate =
                    pool.submit(
                            () ->
                                    Retry.send(
                                            household.owner(),
                                            "POST",
                                            "/api/transactions",
                                            body,
                                            key));
            awaitABackendBlockedBy(first);
            first.rollback();

            ApiResponse ran = duplicate.get(30, TimeUnit.SECONDS);
            assertThat(ran.status()).isEqualTo(201);
            assertThat(ran.header(Retry.REPLAYED)).isEmpty();
            assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
            assertThat(count("transactions")).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------------------ the commit

    @Test
    void a_commit_that_fails_sends_no_trace_of_the_success_the_handler_built() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        jdbc.execute(
                """
                CREATE FUNCTION idempotency_test_refuse() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.note = 'refuse-at-commit' THEN
                        RAISE EXCEPTION 'refused at commit' USING ERRCODE = '23514';
                    END IF;
                    RETURN NULL;
                END $$
                """);
        jdbc.execute(
                """
                CREATE CONSTRAINT TRIGGER idempotency_test_refuse AFTER INSERT ON transactions
                    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
                    EXECUTE FUNCTION idempotency_test_refuse()
                """);
        try {
            ApiResponse failed =
                    Retry.send(
                            household.owner(),
                            "POST",
                            "/api/transactions",
                            "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-20.00\",\"note\":\"refuse-at-commit\"}"
                                    .formatted(current, DATE),
                            Retry.newKey());

            assertThat(failed.status()).as(failed.body()).isGreaterThanOrEqualTo(400);
            assertThat(failed.header("Location"))
                    .as("the handler's Location names a record that does not exist")
                    .isEmpty();
            assertThat(failed.body()).doesNotContain("refuse-at-commit");
            assertThat(failed.header(Retry.REPLAYED)).isEmpty();
            assertThat(count("idempotency_keys")).isZero();
            assertThat(count("transactions")).isZero();
            assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
        } finally {
            jdbc.execute("DROP TRIGGER idempotency_test_refuse ON transactions");
            jdbc.execute("DROP FUNCTION idempotency_test_refuse()");
        }
    }

    @Test
    void a_duplicate_that_waits_too_long_is_told_record_busy_and_writes_nothing() throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        try (Connection first = database.getConnection()) {
            first.setAutoCommit(false);
            insertKey(first, key, body, "{\"from\":\"the first request\"}");

            ApiResponse busy =
                    Retry.send(household.owner(), "POST", "/api/transactions", body, key);

            assertThat(busy.status()).as(busy.body()).isEqualTo(409);
            assertThat(busy.body()).contains("record-busy");
            assertThat(count("transactions")).isZero();
            first.rollback();
        }
        ApiResponse retried = Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        assertThat(retried.status()).as("the same request can simply be sent again").isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
    }

    @Test
    void the_lock_wait_is_back_to_the_databases_own_once_the_key_is_claimed() {
        Household household = seedHousehold();
        String key = Retry.newKey();
        String fingerprint = "a".repeat(64);

        var begun = idempotency.begin(userIdOf(OWNER_EMAIL), new IdempotencyKey(key), fingerprint);

        try {
            assertThat(begun).isInstanceOf(Proceed.class);
            // First thing read, before anything here touches the setting: what a handler would see.
            assertThat(jdbc.queryForObject("SELECT current_setting('lock_timeout')", String.class))
                    .as("the database's own setting, restored after the claim")
                    .isEqualTo("0");
            // And proof that this JdbcTemplate is on the claim's own transaction and connection,
            // so the read above was of the right session and not vacuous.
            jdbc.execute("SET LOCAL lock_timeout = 7000");
            assertThat(jdbc.queryForObject("SELECT current_setting('lock_timeout')", String.class))
                    .isEqualTo("7s");
        } finally {
            idempotency.abort(((Proceed) begun).claim());
        }
        assertThat(household).isNotNull();
    }

    // ------------------------------------------------------------------------------ unchanged

    @Test
    void without_the_header_a_repeat_writes_twice_exactly_as_before() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String body = spend(current, "20.00");

        ApiResponse one = household.owner().post("/api/transactions", body);
        ApiResponse two = household.owner().post("/api/transactions", body);

        assertThat(one.status()).isEqualTo(201);
        assertThat(two.status()).isEqualTo(201);
        assertThat(two.header(Retry.REPLAYED)).isEmpty();
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("60.0000");
        assertThat(count("idempotency_keys")).isZero();
    }

    @Test
    void a_route_that_is_not_marked_ignores_the_header_and_answers_as_it_always_did() {
        Household household = seedHousehold();
        String key = Retry.newKey();
        String body = "{\"name\":\"%s\",\"kind\":\"EXPENSE\",\"parentId\":null}";

        ApiResponse one =
                Retry.send(
                        household.owner(), "POST", "/api/categories", body.formatted("One"), key);
        ApiResponse two =
                Retry.send(
                        household.owner(), "POST", "/api/categories", body.formatted("Two"), key);

        assertThat(one.status()).isEqualTo(201);
        assertThat(two.status()).isEqualTo(201);
        assertThat(one.header("Location")).as("its own headers and body arrive").isPresent();
        assertThat(one.stringField("name")).isEqualTo("One");
        assertThat(one.header(Retry.REPLAYED)).isEmpty();
        assertThat(count("idempotency_keys")).isZero();
    }

    // ------------------------------------------------------------------------------ retention

    @Test
    void a_key_older_than_a_day_behaves_as_new_even_before_the_purge_reaches_it() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        jdbc.update("UPDATE idempotency_keys SET created_at = now() - interval '25 hours'");

        ApiResponse again = Retry.send(household.owner(), "POST", "/api/transactions", body, key);

        assertThat(again.status()).isEqualTo(201);
        assertThat(again.header(Retry.REPLAYED)).as("it was written, not replayed").isEmpty();
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("60.0000");
        assertThat(count("idempotency_keys")).as("the old row was replaced").isEqualTo(1);
    }

    @Test
    void a_key_just_inside_a_day_is_still_replayed() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        String key = Retry.newKey();
        String body = spend(current, "20.00");
        Retry.send(household.owner(), "POST", "/api/transactions", body, key);
        jdbc.update("UPDATE idempotency_keys SET created_at = now() - interval '23 hours'");

        ApiResponse again = Retry.send(household.owner(), "POST", "/api/transactions", body, key);

        assertThat(again.header(Retry.REPLAYED)).contains("true");
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.0000");
    }

    @Test
    void the_purge_deletes_what_is_older_than_a_day_and_nothing_else() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        Retry.send(
                household.owner(),
                "POST",
                "/api/transactions",
                spend(current, "1.00"),
                "old-key-0001");
        Retry.send(
                household.owner(),
                "POST",
                "/api/transactions",
                spend(current, "2.00"),
                "new-key-0001");
        jdbc.update(
                "UPDATE idempotency_keys SET created_at = now() - interval '25 hours'"
                        + " WHERE idem_key = 'old-key-0001'");

        int deleted = purge.purgeExpired();

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT idem_key FROM idempotency_keys", String.class))
                .containsExactly("new-key-0001");
    }

    @Test
    void the_purge_works_through_more_than_one_batch() {
        Household household = seedHousehold();
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        UUID user = userIdOf(OWNER_EMAIL);
        jdbc.update(
                """
                INSERT INTO idempotency_keys (id, household_id, user_id, idem_key,
                       request_fingerprint, response_status, response_body, created_at)
                SELECT gen_random_uuid(), ?, ?, 'bulk-key-' || lpad(n::text, 6, '0'),
                       repeat('a', 64), 201, '{}', now() - interval '30 hours'
                  FROM generate_series(1, 1200) n
                """,
                householdId,
                user);
        assertThat(household).isNotNull();

        int deleted = purge.purgeExpired();

        assertThat(deleted).isEqualTo(1200);
        assertThat(count("idempotency_keys")).isZero();
    }

    // ---------------------------------------------------------------------------------- helpers

    private ApiResponse raced(CountDownLatch start, ApiClient client, String body, String key)
            throws InterruptedException {
        start.await();
        return Retry.send(client, "POST", "/api/transactions", body, key);
    }

    private void insertKey(Connection connection, String key, String body, String response)
            throws Exception {
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        try (var insert =
                connection.prepareStatement(
                        """
                        INSERT INTO idempotency_keys (id, household_id, user_id, idem_key,
                               request_fingerprint, response_status, response_body, created_at)
                        VALUES (?, ?, ?, ?, ?, 201, ?, now())
                        """)) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, householdId);
            insert.setObject(3, userIdOf(OWNER_EMAIL));
            insert.setString(4, key);
            insert.setString(
                    5,
                    RequestFingerprint.of(
                            "POST",
                            "/api/transactions",
                            Map.of(),
                            Map.of(),
                            body.getBytes(StandardCharsets.UTF_8)));
            insert.setString(6, response);
            insert.executeUpdate();
        }
    }

    /** A second household with an owner of its own, which the singleton index normally forbids. */
    private UUID seedAnotherHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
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
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                        });
        return owner;
    }

    private static String spend(UUID account, String amount) {
        return "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-%s\"}"
                .formatted(account, DATE, amount);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
