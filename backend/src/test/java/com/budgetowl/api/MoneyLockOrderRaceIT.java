package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Two writers that move money between the same accounts in opposite directions, at once.
 *
 * <p>The guarantee under test is the one every lock order in the app exists for: neither request is
 * a {@code 5xx}; a lock not granted, or a deadlock PostgreSQL broke, is a retryable {@code 409
 * record-busy} with nothing written; and the balances are exactly what the requests that succeeded
 * moved. Each test asserts the balances, not only the answers.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MoneyLockOrderRaceIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final int ROUNDS = 5;

    @Test
    void transfers_a_to_b_and_b_to_a_at_once_both_record_and_the_balances_add_up()
            throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");

        for (int round = 1; round <= ROUNDS; round++) {
            List<ApiResponse> answers =
                    Concurrently.together(
                            () -> transfer(household.owner(), current, savings, "10.00"),
                            () -> transfer(household.member(), savings, current, "3.00"));

            assertThat(answers)
                    .as("round %d: %s", round, answers)
                    .extracting(ApiResponse::status)
                    .containsExactly(201, 201);
        }

        assertThat(balanceOf(household.owner(), current)).isEqualTo("65.0000");
        assertThat(balanceOf(household.owner(), savings)).isEqualTo("135.0000");
    }

    /**
     * A set-aside from Current into a goal kept in Savings, and a withdrawal from that goal into
     * Current: both lock the pair (the goal's account and the named one) in id order, so whichever
     * way round the money goes they queue.
     */
    @Test
    void a_set_aside_and_a_withdrawal_between_the_same_two_accounts_at_once_both_record()
            throws Exception {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goalKeptIn(household.owner(), savings);

        for (int round = 1; round <= ROUNDS; round++) {
            List<ApiResponse> answers =
                    Concurrently.together(
                            () ->
                                    contribute(
                                            household.owner(),
                                            goal,
                                            "{\"amount\":\"25.00\",\"date\":\"%s\",\"fromAccountId\":\"%s\"}"
                                                    .formatted(TODAY, current)),
                            () ->
                                    contribute(
                                            household.member(),
                                            goal,
                                            "{\"amount\":\"-10.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\"}"
                                                    .formatted(TODAY, current)));

            assertThat(answers)
                    .as("round %d: %s", round, answers)
                    .extracting(ApiResponse::status)
                    .containsExactly(201, 201);
        }

        assertThat(balanceOf(household.owner(), current)).isEqualTo("25.0000");
        assertThat(balanceOf(household.owner(), savings)).isEqualTo("175.0000");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("75.0000");
    }

    /**
     * Pay from Current onto a card, and cash back from that card deposited into Current, at once.
     *
     * <p>Deterministic, not a race: the test holds the card's row, the payment queues on it first,
     * then the cash back. The cash back locks its two accounts in id order, and Current is made to
     * sort first, so it holds Current while it waits for the card; the payment, once it has the
     * card, writes its leg on Current. That write's foreign-key check takes {@code FOR KEY SHARE}
     * on Current, which the account lock ({@code PESSIMISTIC_WRITE}, {@code FOR NO KEY UPDATE} on
     * PostgreSQL) does not block, so the two queue on the card rather than deadlock. A lock on an
     * account taken as {@code FOR UPDATE} would close the cycle and turn one of these into a {@code
     * 409 record-busy}.
     */
    @Test
    void a_card_payment_and_a_cash_back_deposit_into_its_source_account_both_record()
            throws Exception {
        Household household = seedHousehold();

        Interleaved race = payAndDepositCashBack(household);

        assertThat(race.paid().status()).as(race.paid().body()).isEqualTo(201);
        assertThat(race.cashBack().status()).as(race.cashBack().body()).isEqualTo(201);
        assertThat(balanceOf(household.owner(), race.current())).isEqualTo("465.0000");
        assertThat(balanceOf(household.owner(), race.card())).isEqualTo("0.0000");
    }

    // ------------------------------------------------------------------------------- helpers

    record Interleaved(UUID card, UUID current, ApiResponse paid, ApiResponse cashBack) {}

    /**
     * Holds the card, queues Pay from Current behind it, then a cash back deposited into Current,
     * then lets go. Current sorts before the card in the services' id order ({@code TreeSet}).
     */
    Interleaved payAndDepositCashBack(Household household) throws Exception {
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD", "0.00");
        UUID current = account(household.owner(), "Current", "CHECKING", "500.00");
        for (int tries = 1; current.compareTo(card) > 0; tries++) {
            current = account(household.owner(), "Current " + tries, "CHECKING", "500.00");
        }
        UUID item = createTransaction(household.owner(), card, TODAY.toString(), "-40.00", null);
        UUID from = current;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection gate = jdbc.getDataSource().getConnection()) {
            gate.setAutoCommit(false);
            holdRow(gate, "accounts", card);
            Future<ApiResponse> paying =
                    pool.submit(
                            () ->
                                    household
                                            .owner()
                                            .post(
                                                    "/api/accounts/" + card + "/card-payments",
                                                    "{\"fromAccountId\":\"%s\",\"amount\":\"40.00\",\"date\":\"%s\",\"itemIds\":[\"%s\"]}"
                                                            .formatted(from, TODAY, item)));
            awaitBackendsBlockedBy(gate, 1);
            Future<ApiResponse> crediting =
                    pool.submit(
                            () ->
                                    household
                                            .member()
                                            .post(
                                                    "/api/accounts/" + card + "/cash-back",
                                                    "{\"amount\":\"5.00\",\"date\":\"%s\",\"depositAccountId\":\"%s\"}"
                                                            .formatted(TODAY, from)));
            awaitBackendsBlockedBy(gate, 2);
            gate.rollback();
            return new Interleaved(
                    card,
                    current,
                    paying.get(60, TimeUnit.SECONDS),
                    crediting.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private static ApiResponse transfer(ApiClient client, UUID from, UUID to, String amount) {
        return client.post(
                "/api/transfers",
                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\"}"
                        .formatted(from, to, TODAY, amount));
    }

    private static ApiResponse contribute(ApiClient client, UUID goal, String body) {
        return client.post("/api/goals/" + goal + "/contributions", body);
    }

    private static UUID goalKeptIn(ApiClient client, UUID account) {
        ApiResponse created =
                client.post(
                        "/api/goals",
                        "{\"name\":\"Holiday\",\"targetAmount\":\"6000\",\"accountId\":\"%s\"}"
                                .formatted(account));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        "{\"name\":\"%s\",\"type\":\"%s\",\"currency\":\"GBP\",\"openingBalance\":\"%s\"}"
                                .formatted(name, type, opening));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static String balanceOf(ApiClient client, UUID account) {
        return client.get("/api/accounts/" + account).stringField("balance");
    }
}
