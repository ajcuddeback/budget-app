package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.api.NeedsYouCounts;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Linking, syncing and answering, with the account balance asserted after each write. */
@CoversMoneyWrites(
        value = {
            "BankLinkService#save",
            "BankSchedule#afterSingletonsInstantiated",
            "BankSyncService#syncNow",
            "BankSyncWriter#write"
        },
        writers = {
            com.budgetowl.bank.service.BankLinkService.class,
            com.budgetowl.bank.service.BankSyncService.class,
            com.budgetowl.bank.service.BankSyncWriter.class,
            com.budgetowl.config.BankScheduleConfig.class
        })
class BankSyncIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private BankSyncJob job;

    @Test
    void makesNoOutboundCallUntilAnOwnerConnects() {
        Household home = seedHousehold();

        job.runDueWork();
        ok(home.owner().get("/api/bank-connections/status"));
        ok(home.owner().get("/api/bank-connections"));

        assertThat(FAKE.requests).isEmpty();
    }

    @Test
    void refusesToConnectBeforeTheNoticeIsAccepted() {
        Household home = seedHousehold();

        ApiResponse refused =
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("acknowledgement-required");
        assertThat(FAKE.requests).isEmpty();
    }

    @Test
    void refusesATokenTheBridgeRefusesAndCreatesNothing() {
        Household home = seedHousehold();
        acknowledge(home.owner());
        claimStatus = 403;

        ApiResponse refused =
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}");

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("setup-token-rejected");
        assertThat(count("bank_connections")).isZero();
    }

    @Test
    void allowsFiveClaimsAnHour() {
        Household home = seedHousehold();
        acknowledge(home.owner());
        claimStatus = 403;
        String body = "{\"setupToken\":\"" + TOKEN + "\"}";
        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(home.owner().post("/api/bank-connections", body).status()).isEqualTo(422);
        }

        ApiResponse sixth = home.owner().post("/api/bank-connections", body);

        assertThat(sixth.status()).isEqualTo(429);
        assertThat(sixth.header("Retry-After")).isPresent();
        assertThat(FAKE.requests).hasSize(5);
    }

    @Test
    void writesPostedRowsStraightIntoTheLinkedAccount() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(2), "-10.00", PAYEE_SENTINEL)
                .row("t2", daysAgo(1), "25.50", "Refund");

        UUID connection = connectAndLink(home.owner(), "b1", account);

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("115.50");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE external_id LIKE 'sfin1:%'"
                                        + " AND category_id IS NULL AND status = 'CLEARED'",
                                Long.class))
                .isEqualTo(2);
        assertThat(ok(home.owner().get("/api/transactions")).body()).contains("\"synced\":true");
        assertThat(PUBLISHED).as("a sync publishes no TransactionsCreated").isEmpty();
        ApiResponse listed = ok(home.viewer().get("/api/bank-connections"));
        assertThat(listed.stringField("status")).isEqualTo("OK");
        assertThat(listed.stringField("bankBalance")).isEqualTo("100.0000");
    }

    @Test
    void aRuleFilesAndRenamesASyncedRowAndMovesNoMoney() {
        // #97, transaction-rules.md rule 4: rules act on rows a sync writes.
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID food = createCategory(home.owner(), "Food", "EXPENSE", null);
        ApiResponse rule =
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"STARTS_WITH\",\"matchText\":\"kroger\","
                                        + "\"categoryId\":\""
                                        + food
                                        + "\",\"renameTo\":\"Kroger\"}");
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        bank("b1", "Everyday")
                .row("t1", daysAgo(2), "-10.00", "KROGER #123")
                .row("t2", daysAgo(1), "-4.00", "Corner shop");

        connectAndLink(home.owner(), "b1", account);

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("86.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT p.name FROM transactions t JOIN payees p ON p.id = t.payee_id"
                                        + " WHERE t.category_id = ?",
                                String.class,
                                food))
                .isEqualTo("Kroger");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE category_id IS NULL",
                                Long.class))
                .isEqualTo(1);
        assertThat(PUBLISHED).as("still no TransactionsCreated: a rule attaches nothing").isEmpty();
    }

    @Test
    void showsTheBankBalanceBesideOursAndCorrectsNothing() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").balance = "90.00";

        connectAndLink(home.owner(), "b1", account);

        String body = ok(home.owner().get("/api/accounts/" + account)).body();
        assertThat(body)
                .contains("\"ledgerBalance\":\"100.0000\"")
                .contains("\"difference\":\"-10.0000\"");
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void writesNothingTwiceAndNeverBringsADeletedRowBack() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-10.00", "Shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        forgetQuota();

        ok(syncNow(home.owner(), connection));

        assertThat(rows(account)).isEqualTo(1);
        UUID row = jdbc.queryForObject("SELECT id FROM transactions LIMIT 1", UUID.class);
        assertThat(home.owner().delete("/api/transactions/" + row).status()).isEqualTo(204);
        forgetQuota();

        ok(syncNow(home.owner(), connection));

        assertThat(rows(account)).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void writesBothOfTwoIdenticalPurchasesOnConsecutiveDays() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(2), "-3.50", "Coffee");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        forgetQuota();
        bank("b1", "Everyday").row("t2", daysAgo(1), "-3.50", "Coffee");

        ok(syncNow(home.owner(), connection));

        assertThat(rows(account)).isEqualTo(2);
        assertThat(count("bank_pending_matches")).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("93.00");
    }

    @Test
    void ignoresRowsBeforeTheSyncFromDateAndFetchesFromAnEarlierOne() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(10), "-10.00", "Old")
                .row("t2", daysAgo(1), "-1.00", "New");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, link("b1", account, day(3))));
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("99.00");

        ok(
                home.owner()
                        .patch(
                                "/api/bank-account-links/" + linkOf(account),
                                "{\"syncFrom\":\"" + day(20) + "\"}"));
        assertThat(jdbc.queryForObject("SELECT watermark FROM bank_account_links", Object.class))
                .isNull();
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("89.00");
    }

    @Test
    void holdsALikelyMatchWithoutMovingTheBalance() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");

        UUID connection = connectAndLink(home.owner(), "b1", account);

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("88.00");
        assertThat(ok(home.viewer().get("/api/bank-connections/status")).numberField("needsYou"))
                .isEqualTo(1);
        // Asked once: the next sync neither writes it nor asks again.
        forgetQuota();
        ok(syncNow(home.member(), connection));
        assertThat(count("bank_pending_matches")).isEqualTo(1);
        assertThat(rows(account)).isEqualTo(1);
    }

    @Test
    void sameOneAdoptsTheRecordedRowAndMovesNoMoney() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID typed = createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");
        connectAndLink(home.owner(), "b1", account);
        JsonNode question = question(home.member(), 0);

        answer(home.member(), question, "SAME");

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("88.00");
        assertThat(rows(account)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM transactions WHERE id = ?"
                                        + " AND external_id LIKE 'sfin1:%'",
                                String.class, typed))
                .isEqualTo(day(1));
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void newOneWritesTheRowOnceEvenWhenRetried() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");
        connectAndLink(home.owner(), "b1", account);
        JsonNode question = question(home.owner(), 0);
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(home.viewer()).get("sameOne").asLong())
                .isEqualTo(1);
        String path = "/api/bank-matches/" + question.get("id").asString() + "/answer";
        String body = answerBody(question, "NEW");
        var key = java.util.Map.of("Idempotency-Key", UUID.randomUUID().toString());

        ApiResponse first = ok(home.owner().send("POST", path, body, key));
        ApiResponse again = ok(home.owner().send("POST", path, body, key));

        assertThat(again.body()).isEqualTo(first.body());
        assertThat(rows(account)).isEqualTo(2);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("76.00");
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(home.owner()).get("sameOne").asLong())
                .isZero();
    }

    @Test
    void skipNeverWritesAndNeverAsksAgain() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");
        UUID connection = connectAndLink(home.owner(), "b1", account);

        answer(home.owner(), question(home.owner(), 0), "SKIP");
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(rows(account)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("88.00");
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void refusesAnAnswerToAQuestionThatHasChanged() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID typed = createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");
        connectAndLink(home.owner(), "b1", account);
        JsonNode shown = question(home.owner(), 0);
        assertThat(home.owner().delete("/api/transactions/" + typed).status()).isEqualTo(204);

        ApiResponse stale =
                home.owner()
                        .post(
                                "/api/bank-matches/" + shown.get("id").asString() + "/answer",
                                answerBody(shown, "NEW"));

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("bank-match-stale");
        assertThat(rows(account)).isZero();
        // The held row never writes itself; it now offers New one and Skip only.
        JsonNode now = question(home.owner(), 0);
        assertThat(now.path("match").isNull() || now.path("match").isMissingNode()).isTrue();
        ApiResponse same =
                home.owner()
                        .post(
                                "/api/bank-matches/" + now.get("id").asString() + "/answer",
                                answerBody(now, "SAME"));
        assertThat(same.status()).isEqualTo(400);
        answer(home.owner(), now, "NEW");
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("88.00");
    }

    @Test
    void createsAnAccountWithTheBankBalanceAndSyncsOnlyAfterIt() {
        Household home = seedHousehold();
        Bank bank = bank("b1", "Rainy day 4321");
        bank.balance = "250.00";
        bank.balanceAt = daysAgo(2);
        bank.row("before", daysAgo(3), "-10.00", "Counted")
                .row("at", daysAgo(2), "-5.00", "Counted")
                .row("after", daysAgo(1), "-20.00", "New");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ApiResponse saved =
                ok(
                        save(
                                home.owner(),
                                connection,
                                "{\"accountKey\":\""
                                        + key("b1")
                                        + "\",\"action\":\"CREATE\",\"name\":\"Rainy day\","
                                        + "\"type\":\"SAVINGS\"}"));

        UUID account = UUID.fromString(saved.stringField("accountId"));
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("230.00");
        assertThat(rows(account)).isEqualTo(1);
        assertThat(ok(home.owner().get("/api/accounts/" + account)).stringField("lastFour"))
                .isEqualTo("4321");
        ApiResponse moved =
                home.owner()
                        .patch(
                                "/api/bank-account-links/" + linkOf(account),
                                "{\"syncFrom\":\"" + day(30) + "\"}");
        assertThat(moved.status()).isEqualTo(400);
    }

    @Test
    void refusesASaveThatIsNotAgainstACurrentListOrBreaksOneToOne() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID euros =
                UUID.fromString(
                        ok(home.owner()
                                        .post(
                                                "/api/accounts",
                                                "{\"name\":\"Euro\",\"type\":\"CHECKING\","
                                                        + "\"currency\":\"EUR\","
                                                        + "\"openingBalance\":\"0\"}"))
                                .stringField("id"));
        bank("b1", "One");
        bank("b2", "Two");
        bank("points", "Points").currency = "https://bank.example/points";
        UUID connection = connect(home.owner());

        assertThat(save(home.owner(), connection, link("b1", account, null)).stringField("code"))
                .isEqualTo("provider-list-stale");
        listBankAccounts(home.owner(), connection);
        assertThat(save(home.owner(), connection, link("nope", account, null)).stringField("code"))
                .isEqualTo("provider-list-stale");
        assertThat(save(home.owner(), connection, link("b1", euros, null)).status()).isEqualTo(422);
        assertThat(save(home.owner(), connection, link("points", account, null)).status())
                .isEqualTo(422);
        ApiResponse twice =
                save(
                        home.owner(),
                        connection,
                        link("b1", account, null),
                        link("b2", account, null));
        assertThat(twice.stringField("code")).isEqualTo("account-already-linked");
        assertThat(count("bank_account_links")).as("all or nothing").isZero();
        jdbc.update(
                "UPDATE bank_connections SET accounts_listed_at = now() - interval '31 minutes'");
        assertThat(save(home.owner(), connection, link("b1", account, null)).stringField("code"))
                .isEqualTo("provider-list-stale");
    }

    @Test
    void suggestsALinkAndASyncFromDateWithoutApplyingIt() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", "9876");
        createTransaction(home.owner(), account, day(4), "-1.00", null);
        bank("b1", "Premier (9876)");
        UUID connection = connect(home.owner());

        ApiResponse listed = listBankAccounts(home.owner(), connection);

        assertThat(listed.stringField("suggestedAccountId")).isEqualTo(account.toString());
        assertThat(listed.stringField("defaultSyncFrom")).isEqualTo(day(3));
        assertThat(count("bank_account_links")).isZero();
    }

    @Test
    void relinkingMovesOnlyUnattachedRowsAndFetchesNothingTwice() {
        Household home = seedHousehold();
        UUID wrong = createAccount(home.owner(), "Wrong", null);
        UUID right = createAccount(home.owner(), "Right", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(2), "-10.00", "Stays")
                .row("t2", daysAgo(1), "-20.00", "Moves");
        UUID connection = connectAndLink(home.owner(), "b1", wrong);
        // t1 becomes half of a transfer, which a move must not split.
        UUID stays =
                jdbc.queryForObject("SELECT id FROM transactions WHERE amount = -10", UUID.class);
        pairOf(home.owner(), stays);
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
                                        + "\",\"syncFrom\":\""
                                        + day(30)
                                        + "\",\"moveSyncedRows\":true}"));

        assertThat(saved.numberField("moved")).isEqualTo(1);
        assertThat(saved.body()).contains(stays.toString());
        assertThat(accountBalance(home.owner(), right)).isEqualByComparingTo("80.00");
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        assertThat(accountBalance(home.owner(), right)).isEqualByComparingTo("80.00");
        assertThat(count("bank_pending_matches")).isZero();
    }

    /** A second leg for a row, so it is a transfer; returns the group. */
    private UUID pairOf(ApiClient owner, UUID row) {
        UUID group = UUID.randomUUID();
        UUID other = createAccount(owner, "Other", null);
        UUID leg = createTransaction(owner, other, day(2), "10.00", null);
        jdbc.update(
                "UPDATE transactions SET transfer_group_id = ?, payee_id = NULL"
                        + " WHERE id IN (?, ?)",
                group,
                leg,
                row);
        return group;
    }

    @Test
    void unlinkAndDisconnectKeepEveryTransaction() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        createTransaction(home.owner(), account, day(2), "-12.00", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(1), "-12.00", "Held")
                .row("t2", daysAgo(1), "-1.00", "Written");
        UUID connection = connectAndLink(home.owner(), "b1", account);

        assertThat(home.owner().delete("/api/bank-account-links/" + linkOf(account)).status())
                .isEqualTo(204);

        assertThat(count("bank_pending_matches")).isZero();
        assertThat(rows(account)).isEqualTo(2);
        assertThat(home.owner().delete("/api/bank-connections/" + connection).status())
                .isEqualTo(204);
        assertThat(count("bank_connections")).isZero();
        assertThat(count("bank_seen_transactions")).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("87.00");
    }

    @Test
    void listsAnUnreadableRowAndStillAdvancesTheWatermark() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday")
                .row("good", daysAgo(1), "-1.00", "Fine")
                .row("huge", daysAgo(1), "1e600000000", "Bad")
                .row("zero", daysAgo(1), "0.00", "Zero")
                .row("good", daysAgo(1), "-1.00", "Repeat");

        connectAndLink(home.owner(), "b1", account);

        assertThat(rows(account)).isEqualTo(1);
        ApiResponse listed = ok(home.owner().get("/api/bank-connections"));
        assertThat(listed.numberField("unreadableRows")).isEqualTo(2);
        assertThat(listed.stringField("status")).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("SELECT watermark FROM bank_account_links", Object.class))
                .isNotNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT string_agg(column_name, ',') FROM information_schema.columns"
                                        + " WHERE table_name = 'bank_rejected_rows'",
                                String.class))
                .doesNotContain("amount", "payee");

        assertThat(
                        home.member()
                                .delete(
                                        "/api/bank-account-links/"
                                                + linkOf(account)
                                                + "/unreadable-rows")
                                .status())
                .isEqualTo(204);
        assertThat(ok(home.owner().get("/api/bank-connections")).numberField("unreadableRows"))
                .isZero();
    }

    @Test
    void aFailingLinkKeepsItsWatermarkWhileOthersAdvance() {
        Household home = seedHousehold();
        UUID first = createAccount(home.owner(), "First", null);
        UUID second = createAccount(home.owner(), "Second", null);
        bank("b1", "One").row("a", daysAgo(1), "-1.00", "A");
        bank("b2", "Two").row("b", daysAgo(1), "-2.00", "B");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, link("b1", first, day(5)), link("b2", second, day(5))));
        jdbc.update("UPDATE bank_account_links SET watermark = now() - interval '3 days'");
        Instant before = Instant.now().minusSeconds(60);
        banks.get("b2").currency = "USD";
        banks.get("b2").row("c", daysAgo(1), "-7.00", "Refused");
        forgetQuota();

        ApiResponse synced = ok(syncNow(home.owner(), connection));

        assertThat(synced.stringField("status")).isEqualTo("PARTIAL");
        assertThat(synced.body()).contains("\"flag\":\"CURRENCY_MISMATCH\"");
        assertThat(accountBalance(home.owner(), second)).isEqualByComparingTo("98.00");
        assertThat(watermark(first)).isAfter(before);
        assertThat(watermark(second)).isBefore(before);

        banks.remove("b2");
        forgetQuota();
        assertThat(ok(syncNow(home.owner(), connection)).body()).contains("\"flag\":\"MISSING\"");
    }

    private Instant watermark(UUID account) {
        return jdbc.queryForObject(
                        "SELECT watermark FROM bank_account_links WHERE account_id = ?",
                        java.sql.Timestamp.class,
                        account)
                .toInstant();
    }

    @Test
    void dropsTheBankBalanceWhenTheCurrencyNoLongerMatches() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").balance = "90.00";
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(ok(home.owner().get("/api/accounts/" + account)).body())
                .contains("\"difference\":\"-10.0000\"");
        // Nothing is recorded in it, so it may still be re-denominated.
        ok(home.owner().patch("/api/accounts/" + account, "{\"currency\":\"EUR\",\"version\":0}"));
        forgetQuota();

        ApiResponse synced = ok(syncNow(home.owner(), connection));

        assertThat(synced.body())
                .contains("\"flag\":\"CURRENCY_MISMATCH\"")
                .contains("\"bankBalance\":null", "\"balanceAsOf\":null");
        assertThat(ok(home.owner().get("/api/accounts/" + account)).body())
                .doesNotContain("\"ledgerBalance\"", "\"difference\"", "90.0000");
    }

    @Test
    void writesNothingOfALinkOverTheRowCap() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        Bank bank = bank("b1", "Everyday");
        for (int index = 0; index <= 10_000; index++) {
            bank.row("t" + index, daysAgo(1), "-1.00", "Many");
        }

        connectAndLink(home.owner(), "b1", account);

        assertThat(rows(account)).isZero();
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"flag\":\"TOO_MANY_ROWS\"");
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void stopsSyncingAnArchivedAccount() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        ok(home.owner().post("/api/accounts/" + account + "/archive", "{}"));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-1.00", "Late");
        forgetQuota();

        ok(syncNow(home.owner(), connection));

        assertThat(rows(account)).isZero();
    }

    @Test
    void showsEachProviderFailureAsItsState() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        messages.add("Please sign in again at your bank");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(ok(home.viewer().get("/api/bank-connections")).body())
                .contains("Please sign in again at your bank", "\"status\":\"PARTIAL\"");

        accountsStatus = 403;
        forgetQuota();
        assertThat(ok(syncNow(home.owner(), connection)).stringField("status"))
                .isEqualTo("NEEDS_RECONNECT");

        accountsStatus = 500;
        forgetQuota();
        ApiResponse down = syncNow(home.owner(), connection);
        assertThat(down.status()).isEqualTo(502);
        assertThat(down.stringField("code")).isEqualTo("provider-error");

        accountsStatus = 429;
        forgetQuota();
        assertThat(ok(syncNow(home.owner(), connection)).stringField("status"))
                .isEqualTo("RATE_LIMITED");
        forgetQuota();
        int asked = FAKE.requests.size();
        assertThat(syncNow(home.owner(), connection).status()).isEqualTo(429);
        jdbc.update("UPDATE bank_connections SET last_sync_at = now() - interval '7 hours'");
        job.runDueWork();
        assertThat(FAKE.requests).as("waits 24 hours").hasSize(asked);
    }

    @Test
    void limitsSyncNowAndReservesTheSchedulesCalls() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        // One account list and one first sync: two of the eight unscheduled calls.
        UUID connection = connectAndLink(home.owner(), "b1", account);
        settleIn();
        ok(syncNow(home.owner(), connection));
        assertThat(syncNow(home.owner(), connection).status())
                .as("once in 15 minutes")
                .isEqualTo(429);
        for (int more = 0; more < 3; more++) {
            spaceOutSyncNow();
            accountsStatus = 500;
            assertThat(syncNow(home.owner(), connection).status()).isEqualTo(502);
        }
        spaceOutSyncNow();
        assertThat(syncNow(home.owner(), connection).status())
                .as("four times in 24 hours, failures counted")
                .isEqualTo(429);
        accountsStatus = 200;
        listBankAccounts(home.owner(), connection);
        listBankAccounts(home.owner(), connection);
        assertThat(
                        home.owner()
                                .post(
                                        "/api/bank-connections/"
                                                + connection
                                                + "/provider-accounts?refresh=true",
                                        "{}")
                                .status())
                .as("eight unscheduled calls are spent")
                .isEqualTo(429);

        int asked = FAKE.requests.size();
        for (int scheduled = 0; scheduled < 6; scheduled++) {
            jdbc.update("UPDATE bank_connections SET last_sync_at = now() - interval '7 hours'");
            job.runDueWork();
        }

        assertThat(FAKE.requests.size() - asked).as("the other four, and no more").isEqualTo(4);
    }

    private void spaceOutSyncNow() {
        jdbc.update("UPDATE bank_provider_calls SET called_at = called_at - interval '16 minutes'");
    }

    @Test
    void theScheduleSyncsAConnectionThatIsDueAndNoOther() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        connectAndLink(home.owner(), "b1", account);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-4.00", "Later");
        int asked = FAKE.requests.size();

        job.runDueWork();
        assertThat(FAKE.requests).hasSize(asked);
        jdbc.update("UPDATE bank_connections SET last_sync_at = now() - interval '7 hours'");
        job.runDueWork();

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("96.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_connection_events WHERE event = 'SYNCED'"
                                        + " AND actor_user_id IS NULL",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void recordsEveryActionWithCountsOnly() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-10.00", PAYEE_SENTINEL);
        UUID connection = connectAndLink(home.owner(), "b1", account);
        ok(
                home.owner()
                        .put(
                                "/api/bank-connections/" + connection + "/credential",
                                "{\"setupToken\":\"" + TOKEN + "\"}"));
        home.owner().delete("/api/bank-account-links/" + linkOf(account));
        home.owner().delete("/api/bank-connections/" + connection);

        ApiResponse events = ok(home.owner().get("/api/admin/bank-connections/events"));

        assertThat(events.body())
                .contains("CONNECTED", "LINKED", "SYNCED", "RECONNECTED", "UNLINKED")
                .contains("DISCONNECTED", "\"written\":1")
                .doesNotContain(PAYEE_SENTINEL, "-10.0", "Everyday", "Checking", "SENTINEL");
    }

    @Test
    void storesTheCredentialSealed() {
        Household home = seedHousehold();

        connect(home.owner());

        byte[] secret = jdbc.queryForObject("SELECT secret FROM bank_connections", byte[].class);
        assertThat(new String(secret, java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("SENTINEL");
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .doesNotContain("SENTINEL", FakeSimpleFin.HOST);
    }

    // ----------------------------------------------------------------------------- helpers

    private JsonNode question(ApiClient client, int index) {
        return JSON.readTree(ok(client.get("/api/bank-matches")).body()).get("content").get(index);
    }

    private static String answerBody(JsonNode question, String answer) {
        return "{\"answer\":\""
                + answer
                + "\",\"matchToken\":\""
                + question.get("matchToken").asString()
                + "\"}";
    }

    private void answer(ApiClient client, JsonNode question, String answer) {
        ok(
                client.post(
                        "/api/bank-matches/" + question.get("id").asString() + "/answer",
                        answerBody(question, answer)));
    }
}
