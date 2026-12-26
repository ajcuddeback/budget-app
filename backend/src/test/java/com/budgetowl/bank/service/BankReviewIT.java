package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.bank.persistence.BankFeedStore;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The findings of the Phase B security review, each held by a test. */
@CoversMoneyWrites(
        value = {"BankMatchService#answer"},
        writers = {com.budgetowl.bank.service.BankMatchService.class})
class BankReviewIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private BankSyncJob job;
    @Autowired private BankFeedStore feed;

    @Test
    void refusesToDeleteALinkedAccountSoTheLinkStaysTheOwners() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        connectAndLink(home.owner(), "b1", account);

        for (ApiClient who : new ApiClient[] {home.member(), home.owner()}) {
            ApiResponse refused = who.delete("/api/accounts/" + account);
            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("account-bank-linked");
        }

        assertThat(count("bank_account_links")).isEqualTo(1);
        ok(home.owner().delete("/api/bank-account-links/" + linkOf(account)));
        assertThat(home.member().delete("/api/accounts/" + account).status()).isEqualTo(204);
    }

    @Test
    void aRestoreSuspensionDoesNotHideALaterLostRole() {
        Household home = seedHousehold();
        role(home, "OWNER");
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(second, "b1", account);
        jdbc.update("DELETE FROM instance_restore_marker");
        job.runDueWork();
        assertThat(suspendReason()).isEqualTo("RESTORED");

        role(home, "MEMBER");
        role(home, "OWNER");

        assertThat(suspendReason()).isEqualTo("OWNER_LOST_ROLE");
        ApiResponse resume =
                home.owner().post("/api/bank-connections/" + connection + "/resume", "{}");
        assertThat(resume.stringField("code")).isEqualTo("connection-suspended");
    }

    @Test
    void aRemovalThatWaitedDoesNotWriteBackWhatAReconnectChanged() throws Exception {
        Household home = seedHousehold();
        role(home, "OWNER");
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);
        connect(second);
        UUID first = userIdOf(OWNER_EMAIL);
        String path = "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL);

        // What a reconnect by the first owner commits, while the removal waits for the row.
        ApiResponse removed =
                whileTheConnectionIsHeld(
                        () -> home.owner().delete(path),
                        "UPDATE bank_connections SET created_by = '"
                                + first
                                + "', nonce = decode(repeat('ab', 12), 'hex')");

        assertThat(removed.status()).isEqualTo(204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT created_by::text || ' ' || encode(nonce, 'hex') || ' '"
                                        + " || status FROM bank_connections",
                                String.class))
                .isEqualTo(first + " " + "ab".repeat(12) + " OK");
    }

    @Test
    void aSyncFromChangeThatWaitedKeepsTheWatermarkASyncWrote() throws Exception {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        connectAndLink(home.owner(), "b1", account);
        String path = "/api/bank-account-links/" + linkOf(account);

        ok(
                whileTheConnectionIsHeld(
                        () -> home.owner().patch(path, "{\"syncFrom\":\"" + day(1) + "\"}"),
                        "UPDATE bank_account_links SET watermark = TIMESTAMPTZ"
                                + " '2030-01-01 00:00:00Z'"));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT watermark = TIMESTAMPTZ '2030-01-01 00:00:00Z'"
                                        + " FROM bank_account_links",
                                Boolean.class))
                .isTrue();
    }

    /** Holds the connection row, starts the request, makes the change once it waits, commits. */
    private ApiResponse whileTheConnectionIsHeld(Supplier<ApiResponse> request, String change)
            throws Exception {
        try (Connection holder = Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            holder.setAutoCommit(false);
            execute(holder, "SELECT id FROM bank_connections FOR UPDATE");
            CompletableFuture<ApiResponse> waiting = CompletableFuture.supplyAsync(request);
            awaitABackendBlockedBy(holder);
            execute(holder, change);
            holder.commit();
            return waiting.get(30, TimeUnit.SECONDS);
        }
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.execute();
        }
    }

    @Test
    void relinkingLeavesReconciledRowsAndRowsAHoldingPointsAt() {
        Household home = seedHousehold();
        UUID wrong = createAccount(home.owner(), "Wrong", null);
        UUID right = createAccount(home.owner(), "Right", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(1), "-1.00", "Plain")
                .row("t2", daysAgo(1), "-2.00", "Reconciled")
                .row("t3", daysAgo(1), "4.00", "Metal")
                .row("t4", daysAgo(1), "8.00", "Sale");
        UUID connection = connectAndLink(home.owner(), "b1", wrong);
        UUID reconciled = rowOf("-2");
        UUID metal = rowOf("4");
        UUID sale = rowOf("8");
        jdbc.update("UPDATE transactions SET status = 'RECONCILED' WHERE id = ?", reconciled);
        holdings(metal, sale);
        for (UUID held : new UUID[] {reconciled, metal, sale}) {
            assertThat(
                            feed.move(
                                    jdbc.queryForObject("SELECT id FROM households", UUID.class),
                                    held,
                                    right,
                                    "GBP"))
                    .as("the update itself refuses")
                    .isFalse();
        }
        listBankAccounts(home.owner(), connection);

        ApiResponse saved =
                ok(
                        save(
                                home.owner(),
                                connection,
                                "{\"accountKey\":\""
                                        + key("b1")
                                        + "\",\"action\":\"LINK\",\"accountId\":\""
                                        + right
                                        + "\",\"moveSyncedRows\":true}"));

        assertThat(saved.numberField("moved")).isEqualTo(1);
        assertThat(saved.body()).contains(reconciled.toString(), metal.toString(), sale.toString());
        assertThat(rows(wrong)).isEqualTo(3);
        assertThat(accountBalance(home.owner(), wrong)).isEqualByComparingTo("110.00");
        assertThat(accountBalance(home.owner(), right)).isEqualByComparingTo("99.00");
    }

    private UUID rowOf(String amount) {
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE amount = ?::numeric", UUID.class, amount);
    }

    private void holdings(UUID metalRow, UUID saleRow) {
        UUID asset = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO assets (id, household_id, name, kind, currency, valuation, sold_on,"
                        + " sold_amount, sold_transaction_id) SELECT ?, id, 'Bike', 'OTHER', 'GBP',"
                        + " 'MANUAL', CURRENT_DATE, 8, ? FROM households",
                asset,
                saleRow);
        jdbc.update(
                "INSERT INTO metal_entries (id, household_id, asset_id, kind, entry_date,"
                        + " quantity, amount, transaction_id) SELECT gen_random_uuid(), id, ?,"
                        + " 'SOLD', CURRENT_DATE, 1, 4, ? FROM households",
                asset,
                metalRow);
    }

    @Test
    void doesNotAskForTheAccountListWhileRateLimited() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        accountsStatus = 429;
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        forgetQuota();
        accountsStatus = 200;
        int asked = FAKE.requests.size();

        ApiResponse refused =
                home.owner()
                        .post(
                                "/api/bank-connections/"
                                        + connection
                                        + "/provider-accounts?refresh=true",
                                "{}");

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.header("Retry-After")).isPresent();
        // SimpleFIN's own limit, said as SimpleFIN's (rule 15).
        assertThat(refused.stringField("code")).isEqualTo("provider-rate-limited");
        assertThat(FAKE.requests).hasSize(asked);
    }

    @Test
    void saysWhenSyncNowIsAllowedBeforeItIsRefused() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(connections(home))
                .contains("\"syncNowAllowedAt\":null", "\"syncNowBlockedReason\":null");

        ApiResponse synced = ok(syncNow(home.owner(), connection));

        assertThat(synced.stringField("syncNowBlockedReason")).isEqualTo("rate-limited");
        Instant allowed = Instant.parse(synced.stringField("syncNowAllowedAt"));
        assertThat(allowed)
                .isBetween(Instant.now().plusSeconds(840), Instant.now().plusSeconds(901));

        forgetQuota();
        accountsStatus = 429;
        ApiResponse limited = ok(syncNow(home.owner(), connection));
        assertThat(Instant.parse(limited.stringField("syncNowAllowedAt")))
                .as("the provider's wait outlasts our own")
                .isAfter(Instant.now().plusSeconds(23 * 3600));

        jdbc.update("DELETE FROM instance_restore_marker");
        assertThat(connections(home))
                .contains("\"syncNowBlockedReason\":\"connection-suspended\"")
                .contains("\"syncNowAllowedAt\":null");
    }

    @Test
    void saysSyncInProgressWhileOneHoldsTheConnection() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        connectAndLink(home.owner(), "b1", account);
        jdbc.update(
                "UPDATE bank_connections SET lease_token = gen_random_uuid(),"
                        + " lease_expires_at = now() + interval '1 minute'");

        assertThat(connections(home)).contains("\"syncNowBlockedReason\":\"sync-in-progress\"");
    }

    @Test
    void saysWhetherALinkCreatedItsAccountAndWillNotMoveRowsIntoANewOne() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        bank("b2", "Savings");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        String create =
                "{\"accountKey\":\""
                        + key("b2")
                        + "\",\"action\":\"CREATE\",\"name\":\"Savings\","
                        + "\"type\":\"SAVINGS\"";

        ApiResponse refused =
                save(
                        home.owner(),
                        connection,
                        link("b1", account, null),
                        create + ",\"moveSyncedRows\":true}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("move-needs-existing-account");
        assertThat(count("bank_account_links")).isZero();
        assertThat(count("accounts")).isEqualTo(1);
        ok(save(home.owner(), connection, link("b1", account, null), create + "}"));
        assertThat(listBankAccounts(home.owner(), connection).body())
                .containsSubsequence("Everyday", "\"createdAccount\":false")
                .containsSubsequence("Savings", "\"createdAccount\":true");
    }

    @Test
    void keepsStepOneForOpenBankQuestionsAndCountsThem() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        createTransaction(home.owner(), account, day(2), "-12.00", null);
        assertThat(currentWeek(home)).doesNotContain("bankQuestions", "WHATS_NEW");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");

        connectAndLink(home.owner(), "b1", account);

        String week = currentWeek(home);
        JsonNode first = JSON.readTree(week).get("steps").get(0);
        assertThat(first.get("step").asString()).isEqualTo("WHATS_NEW");
        assertThat(first.get("bankQuestions").asInt()).isEqualTo(1);
        assertThat(first.get("questions").asInt()).isEqualTo(1);
        assertThat(first.get("answeredCount").asInt()).isZero();
        assertThat(first.get("answered").asBoolean()).isFalse();

        JsonNode question =
                JSON.readTree(ok(home.member().get("/api/bank-matches")).body())
                        .get("content")
                        .get(0);
        ok(
                home.member()
                        .post(
                                "/api/bank-matches/" + question.get("id").asString() + "/answer",
                                "{\"answer\":\"SKIP\",\"matchToken\":\""
                                        + question.get("matchToken").asString()
                                        + "\"}"));
        assertThat(currentWeek(home)).doesNotContain("bankQuestions", "WHATS_NEW");
    }

    @Test
    void neverMovesRowsIntoAnAccountOpenedWithTheBankBalanceEvenAfterUnlinking() {
        Household home = seedHousehold();
        UUID wrong = createAccount(home.owner(), "Wrong", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-1.00", "Shop");
        bank("b2", "Savings");
        UUID connection = connectAndLink(home.owner(), "b1", wrong);
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key("b2")
                                + "\",\"action\":\"CREATE\",\"name\":\"Savings\","
                                + "\"type\":\"SAVINGS\"}"));
        UUID opened =
                jdbc.queryForObject("SELECT id FROM accounts WHERE name = 'Savings'", UUID.class);
        ok(home.owner().delete("/api/bank-account-links/" + linkOf(opened)));
        forgetQuota();
        assertThat(listBankAccounts(home.owner(), connection).body())
                .containsSubsequence("\"name\":\"Savings\"", "\"openedFromBank\":true")
                .containsSubsequence("\"name\":\"Wrong\"", "\"openedFromBank\":false");

        ApiResponse refused =
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key("b1")
                                + "\",\"action\":\"LINK\",\"accountId\":\""
                                + opened
                                + "\",\"moveSyncedRows\":true}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("move-into-bank-opened-account");
        assertThat(rows(opened)).isZero();
        assertThat(accountBalance(home.owner(), opened)).isEqualByComparingTo("100.00");
        assertThat(accountBalance(home.owner(), wrong)).isEqualByComparingTo("99.00");
    }

    @Test
    void relinkingABankOpenedAccountStartsNoEarlierThanItsOpeningBalance() {
        Household home = seedHousehold();
        Bank bank = bank("b1", "Savings");
        bank.balance = "250.00";
        bank.balanceAt = daysAgo(3);
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key("b1")
                                + "\",\"action\":\"CREATE\",\"name\":\"Savings\","
                                + "\"type\":\"SAVINGS\"}"));
        UUID account = jdbc.queryForObject("SELECT id FROM accounts", UUID.class);
        ok(home.owner().delete("/api/bank-account-links/" + linkOf(account)));
        // Posted on the opening day before the balance was taken: it is in the balance already.
        bank.row("counted", daysAgo(3).minusSeconds(3600), "-5.00", "Counted")
                .row("after", daysAgo(1), "-20.00", "After");
        forgetQuota();
        assertThat(listBankAccounts(home.owner(), connection).body())
                .contains("\"openedFromBankOn\":\"" + day(3) + "\"")
                .contains("\"defaultSyncFrom\":\"" + day(3) + "\"");

        ApiResponse earlier = save(home.owner(), connection, link("b1", account, day(4)));

        assertThat(earlier.status()).isEqualTo(400);
        assertThat(earlier.stringField("code")).isEqualTo("sync-from-before-opening");
        assertThat(count("bank_account_links")).isZero();

        ok(save(home.owner(), connection, link("b1", account, null)));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sync_from::text FROM bank_account_links", String.class))
                .isEqualTo(day(3));
        assertThat(connections(home)).contains("\"createdAccount\":false");
        assertThat(rows(account)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("230.00");

        String path = "/api/bank-account-links/" + linkOf(account);
        ApiResponse patched = home.owner().patch(path, "{\"syncFrom\":\"" + day(4) + "\"}");
        assertThat(patched.stringField("code")).isEqualTo("sync-from-before-opening");
        ok(home.owner().patch(path, "{\"syncFrom\":\"" + day(2) + "\"}"));
        ok(home.owner().patch(path, "{\"syncFrom\":\"" + day(3) + "\"}"));
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("230.00");
    }

    @Test
    void acceptsTheOpeningDateItselfWhenRelinking() {
        Household home = seedHousehold();
        Bank bank = bank("b1", "Savings");
        bank.balanceAt = daysAgo(3);
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key("b1")
                                + "\",\"action\":\"CREATE\",\"name\":\"Savings\","
                                + "\"type\":\"SAVINGS\"}"));
        UUID account = jdbc.queryForObject("SELECT id FROM accounts", UUID.class);
        ok(home.owner().delete("/api/bank-account-links/" + linkOf(account)));

        ok(save(home.owner(), connection, link("b1", account, day(3))));

        assertThat(count("bank_account_links")).isEqualTo(1);
    }

    private String currentWeek(Household home) {
        return ok(home.viewer().get("/api/check-ins/current")).body();
    }

    private String connections(Household home) {
        return ok(home.owner().get("/api/bank-connections")).body();
    }

    private void role(Household home, String role) {
        ok(
                home.owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"" + role + "\"}"));
    }

    private String suspendReason() {
        return jdbc.queryForObject("SELECT suspend_reason FROM bank_connections", String.class);
    }
}
