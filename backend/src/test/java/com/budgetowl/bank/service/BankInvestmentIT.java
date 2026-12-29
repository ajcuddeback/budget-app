package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A brokerage tracked as an investment (#99, bank-connections.md rule 32a): every sync records the
 * bank's balance as the investment's value and fills its positions from the bank's holdings, and no
 * ledger row is ever written. Against the in-process fake bridge.
 */
@CoversMoneyWrites(
        value = {"InvestmentBankService#recordFromSync"},
        writers = {com.budgetowl.asset.service.InvestmentBankService.class})
class BankInvestmentIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    /** Their investment and their real link to it, on a copy of this household's connection. */
    private record Theirs(UUID asset, UUID link) {}

    private Theirs seedTheirTrackedInvestment() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        UUID link = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'USD')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO assets (id, household_id, name, kind, currency,"
                                            + " valuation) VALUES (?, ?, 'Her ISA', 'INVESTMENT',"
                                            + " 'USD', 'MANUAL')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO bank_connections (id, household_id, provider,"
                                            + " secret, nonce, key_id, status, confirmed_marker,"
                                            + " created_by) SELECT ?, ?, provider, secret, nonce,"
                                            + " key_id, 'OK', gen_random_uuid(), ?"
                                            + " FROM bank_connections LIMIT 1",
                                    connection,
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO bank_investment_links (id, household_id,"
                                            + " connection_id, asset_id, provider_account_hash,"
                                            + " bank_name, account_name)"
                                            + " VALUES (?, ?, ?, ?, repeat('c', 64), 'Bank', 'Her ISA')",
                                    link,
                                    household,
                                    connection,
                                    asset);
                        });
        return new Theirs(asset, link);
    }

    private static String invest(String bankAccountId, String name) {
        return """
               {"accountKey":"%s","action":"INVEST","name":"%s"}
               """
                .formatted(key(bankAccountId), name);
    }

    private static String investInto(String bankAccountId, UUID asset) {
        return """
               {"accountKey":"%s","action":"INVEST","assetId":"%s"}
               """
                .formatted(key(bankAccountId), asset);
    }

    private static String holding(String symbol, String shares, String value) {
        return """
               {"id":"h-%s","symbol":"%s","description":"%s fund","shares":"%s",
                "market_value":"%s","currency":"USD","cost_basis":"1.00"}
               """
                .formatted(symbol, symbol, symbol, shares, value);
    }

    private Bank brokerage() {
        Bank bank = bank("b1", "Brokerage 1234");
        bank.currency = "USD";
        bank.balance = "12000.50";
        bank.holdings =
                "[" + holding("VTI", "30", "9000.00") + "," + holding("BND", "40", "2800.00") + "]";
        return bank;
    }

    private UUID investmentOf(String bankAccountId) {
        return jdbc.queryForObject(
                "SELECT asset_id FROM bank_investment_links WHERE provider_account_hash = ?",
                UUID.class,
                key(bankAccountId));
    }

    private JsonNode holdings(ApiClient client, UUID asset) {
        return JSON.readTree(ok(client.get("/api/assets/" + asset + "/positions")).body());
    }

    private JsonNode connection(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/bank-connections")).body()).path("content").get(0);
    }

    @Test
    void tracks_a_brokerage_as_a_new_investment_valued_by_the_bank_and_writes_no_row() {
        Household household = seedHousehold();
        brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        long accountsBefore = count("accounts");

        ok(save(household.owner(), connection, invest("b1", "Brokerage")));

        UUID asset = investmentOf("b1");
        ApiResponse investment = ok(household.owner().get("/api/assets/" + asset));
        assertThat(investment.stringField("kind")).isEqualTo("INVESTMENT");
        assertThat(investment.stringField("valuation")).isEqualTo("MANUAL");
        assertThat(investment.stringField("value")).isEqualTo("12000.5000");
        assertThat(investment.stringField("valueSource")).isEqualTo("BANK");
        assertThat(investment.body()).contains("\"bankLinked\":true");
        // No ledger, no account: a valuation is not money moving.
        assertThat(count("transactions")).isZero();
        assertThat(count("accounts")).isEqualTo(accountsBefore);
        assertThat(count("bank_account_links")).isZero();

        JsonNode held = holdings(household.owner(), asset);
        assertThat(held.path("bankLinked").asBoolean()).isTrue();
        assertThat(held.path("positions")).hasSize(2);
        assertThat(held.path("positions").toString())
                .contains("\"symbol\":\"BND\"")
                .contains("\"symbol\":\"VTI\"")
                .contains("\"source\":\"BANK\"");
        assertThat(held.path("cash").path("value").asString()).isEqualTo("200.5000");
        assertThat(held.path("positions").get(1).path("price").path("price").asString())
                .isEqualTo("300.0000");

        JsonNode link = connection(household.owner()).path("investments").get(0);
        assertThat(link.path("assetId").asString()).isEqualTo(asset.toString());
        assertThat(link.path("bankValue").asString()).isEqualTo("12000.5000");
        assertThat(link.path("holdingsRead").asInt()).isEqualTo(2);
        assertThat(link.path("createdAsset").asBoolean()).isTrue();
    }

    @Test
    void a_second_sync_records_the_new_value_and_only_the_differences_in_holdings() {
        Household household = seedHousehold();
        Bank bank = brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        UUID asset = investmentOf("b1");
        long entries = count("investment_entries");

        forgetQuota();
        ok(syncNow(household.owner(), connection));
        assertThat(count("investment_entries")).isEqualTo(entries);
        assertThat(count("asset_values")).isEqualTo(1);

        // The bank sold the bonds and bought more of the fund.
        bank.balance = "13000.00";
        bank.holdings = "[" + holding("VTI", "42.5", "12750.00") + "]";
        forgetQuota();
        ok(syncNow(household.owner(), connection));

        JsonNode held = holdings(household.owner(), asset);
        assertThat(ok(household.owner().get("/api/assets/" + asset)).stringField("value"))
                .isEqualTo("13000.0000");
        assertThat(count("asset_values")).isEqualTo(1);
        assertThat(held.path("positions").toString()).contains("\"quantity\":\"42.50000000\"");
        assertThat(held.path("positions").toString()).contains("\"quantity\":\"0.00000000\"");
        assertThat(held.path("cash").path("value").asString()).isEqualTo("250.0000");
        assertThat(count("transactions")).isZero();
        // Each position's first figure from the bank is its opening entry; the differences are not.
        assertThat(
                        jdbc.queryForList(
                                "SELECT p.symbol, count(e.id) FILTER (WHERE e.opening) AS openings"
                                        + " FROM investment_positions p JOIN investment_entries e"
                                        + " ON e.position_id = p.id GROUP BY p.symbol"))
                .isNotEmpty()
                .allSatisfy(row -> assertThat(((Number) row.get("openings")).longValue()).isOne());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM investment_entries WHERE NOT opening",
                                Long.class))
                .isPositive();
    }

    @Test
    void holdings_that_cannot_be_read_fail_nothing_and_the_value_is_still_recorded() {
        Household household = seedHousehold();
        Bank bank = brokerage();
        bank.holdings =
                "[{\"symbol\":\"BAD TICKER\",\"shares\":\"x\"}," + holding("VTI", "1", "100") + "]";
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));

        UUID asset = investmentOf("b1");
        assertThat(ok(household.owner().get("/api/assets/" + asset)).stringField("value"))
                .isEqualTo("12000.5000");
        JsonNode link = connection(household.owner()).path("investments").get(0);
        assertThat(link.path("holdingsSkipped").asInt()).isEqualTo(1);
        // With one unreadable, the rest are applied but no cash is guessed.
        assertThat(holdings(household.owner(), asset).path("cash").isNull()).isTrue();

        bank.holdings = "{\"not\":\"a list\"}";
        forgetQuota();
        ApiResponse synced = ok(syncNow(household.owner(), connection));
        assertThat(synced.stringField("status")).isEqualTo("OK");
    }

    @Test
    void names_in_emoji_and_other_astral_characters_fit_by_character_and_fail_nothing() {
        Household household = seedHousehold();
        Bank bank = brokerage();
        // 80 emoji: 80 characters to the database, 160 UTF-16 units to String.length().
        String smiles = "\uD83D\uDE00".repeat(80);
        // 150 mathematical letters from the astral plane: cut to 100, never splitting one.
        String letters = "\uD835\uDD18".repeat(150);
        bank.holdings =
                "[{\"symbol\":\"VTI\",\"description\":\"%s\",\"shares\":\"1\",\"market_value\":\"100\"},"
                                .formatted(smiles)
                        + "{\"symbol\":\"BND\",\"description\":\"%s\",\"shares\":\"2\",\"market_value\":\"150\"}]"
                                .formatted(letters);
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);

        ok(save(household.owner(), connection, invest("b1", "Brokerage")));

        UUID asset = investmentOf("b1");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM investment_positions WHERE symbol = 'VTI'",
                                String.class))
                .isEqualTo(smiles);
        String cut =
                jdbc.queryForObject(
                        "SELECT name FROM investment_positions WHERE symbol = 'BND'", String.class);
        assertThat(cut.codePointCount(0, cut.length())).isEqualTo(100);
        assertThat(cut).isEqualTo("\uD835\uDD18".repeat(100));
        assertThat(
                        connection(household.owner())
                                .path("investments")
                                .get(0)
                                .path("holdingsRead")
                                .asInt())
                .isEqualTo(2);
        assertThat(ok(household.owner().get("/api/assets/" + asset)).stringField("value"))
                .isEqualTo("12000.5000");
    }

    @Test
    void an_investment_that_fails_to_write_is_skipped_and_every_other_account_still_syncs() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", null);
        bank("b2", "Everyday")
                .row("t1", daysAgo(2), "-10.00", "Shop")
                .row("t2", daysAgo(1), "25.50", "Refund");
        Bank bank = brokerage();
        bank.holdings = "[" + holding("BOOM", "1", "100") + "]";
        // Stands in for any failure nobody foresaw: the database refuses this one position.
        jdbc.execute(
                """
                CREATE FUNCTION test_refuse_boom() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                  IF NEW.symbol = 'BOOM' THEN RAISE EXCEPTION 'refused for the test'; END IF;
                  RETURN NEW;
                END $$""");
        jdbc.execute(
                "CREATE TRIGGER test_refuse_boom BEFORE INSERT ON investment_positions"
                        + " FOR EACH ROW EXECUTE FUNCTION test_refuse_boom()");
        try {
            UUID connection = connect(household.owner());
            listBankAccounts(household.owner(), connection);

            ApiResponse saved =
                    ok(
                            save(
                                    household.owner(),
                                    connection,
                                    link("b2", checking, day(30)),
                                    invest("b1", "Brokerage")));

            assertThat(saved.status()).isEqualTo(200);
            // The checking account's rows came in.
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM transactions WHERE account_id = ?",
                                    Long.class,
                                    checking))
                    .isEqualTo(2);
            // The investment's write rolled back on its own: no value, no position, and the
            // holding is counted as skipped.
            UUID asset = investmentOf("b1");
            assertThat(count("investment_positions")).isZero();
            JsonNode link = connection(household.owner()).path("investments").get(0);
            assertThat(link.path("holdingsRead").asInt()).isZero();
            assertThat(link.path("holdingsSkipped").asInt()).isEqualTo(1);
            assertThat(connection(household.owner()).path("status").asString())
                    .isEqualTo("PARTIAL");
            assertThat(asset).isNotNull();
        } finally {
            jdbc.execute("DROP TRIGGER test_refuse_boom ON investment_positions");
            jdbc.execute("DROP FUNCTION test_refuse_boom()");
        }
    }

    @Test
    void another_households_investment_and_link_are_not_found_by_cookie_or_phone_token() {
        Household household = seedHousehold();
        brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        Theirs theirs = seedTheirTrackedInvestment();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        for (ApiClient caller : List.of(household.owner(), phone)) {
            ApiResponse tracked = save(caller, connection, investInto("b1", theirs.asset()));
            assertThat(tracked.status()).isEqualTo(404);
            ApiResponse untracked = caller.delete("/api/bank-investment-links/" + theirs.link());
            assertThat(untracked.status()).isEqualTo(404);
        }

        // Nothing of theirs moved, and nothing of ours was made from it.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_investment_links WHERE id = ?",
                                Long.class,
                                theirs.link()))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_investment_links"
                                        + " WHERE asset_id = ? AND connection_id = ?",
                                Long.class,
                                theirs.asset(),
                                connection))
                .isZero();
        assertThat(count("asset_values")).isZero();
    }

    /** A checking account linked beside a GBP brokerage tracked as an investment. */
    private record Linked(UUID connection, UUID checking, UUID investment, Bank brokerage) {}

    private Linked checkingBesideABrokerage(Household household) {
        UUID checking = createAccount(household.owner(), "Checking", null);
        bank("b2", "Everyday").row("t1", daysAgo(1), "-10.00", "Shop");
        Bank broker = brokerage();
        broker.currency = "GBP";
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(
                save(
                        household.owner(),
                        connection,
                        link("b2", checking, day(30)),
                        invest("b1", "Brokerage")));
        return new Linked(connection, checking, investmentOf("b1"), broker);
    }

    /**
     * Waits until {@code count} backends wait to lock an account row. The first in line waits on
     * the holder; any later one waits behind it (Postgres names the first waiter as its blocker),
     * so both are counted by what they wait for rather than by whom. A sync's investment step,
     * waiting on the investment row the sale holds, is not counted: only once it has given up and
     * the sync has gone on to the accounts does the count reach two.
     */
    private void awaitAccountWaiters(int count) throws Exception {
        for (int poll = 0; poll < 600; poll++) {
            Long waiting =
                    jdbc.queryForObject(
                            "SELECT count(*) FROM pg_stat_activity"
                                    + " WHERE datname = current_database()"
                                    + " AND wait_event_type = 'Lock'"
                                    + " AND query ILIKE '%from accounts%for%update%'",
                            Long.class);
            if (waiting != null && waiting >= count) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(count + " never waited for the held account");
    }

    private static void lockAccount(java.sql.Connection holder, UUID account) throws Exception {
        try (java.sql.PreparedStatement lock =
                holder.prepareStatement("SELECT id FROM accounts WHERE id = ? FOR UPDATE")) {
            lock.setObject(1, account);
            lock.executeQuery().close();
        }
    }

    /**
     * The order that used to hang (#99): a member's sale holds the investment and waits for the
     * account it pays into, while a sync wants the investment. Here the account is held by the
     * test, so the sale is certainly holding the investment and waiting when the sync starts. The
     * sync records investments before it locks any account, and waits for the investment only
     * briefly: it skips it, flags it, then waits for the account like the sale. Both finish.
     */
    @Test
    @Timeout(180)
    void a_sale_into_the_linked_account_during_a_sync_and_the_sync_both_finish() throws Exception {
        Household household = seedHousehold();
        Linked linked = checkingBesideABrokerage(household);
        linked.brokerage().balance = "13000.00";
        forgetQuota();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        ApiResponse sold;
        ApiResponse synced;
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            lockAccount(holder, linked.checking());
            Future<ApiResponse> selling =
                    pool.submit(
                            () ->
                                    household
                                            .owner()
                                            .post(
                                                    "/api/assets/" + linked.investment() + "/sale",
                                                    ("{\"amount\":\"12500.00\",\"date\":\"%s\","
                                                                    + "\"intoAccountId\":\"%s\"}")
                                                            .formatted(
                                                                    today(), linked.checking())));
            awaitAccountWaiters(1);
            Future<ApiResponse> syncing =
                    pool.submit(() -> syncNow(household.owner(), linked.connection()));
            // The sync gave up on the investment and now waits for the account too.
            awaitAccountWaiters(2);
            holder.commit();
            sold = selling.get(60, TimeUnit.SECONDS);
            synced = syncing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(sold.status()).as(sold.body()).isBetween(200, 201);
        assertThat(synced.status()).as(synced.body()).isEqualTo(200);
        assertThat(synced.stringField("status")).isEqualTo("PARTIAL");
        JsonNode link = connection(household.owner()).path("investments").get(0);
        assertThat(link.path("flag").asString()).isEqualTo("NOT_RECORDED");
        assertThat(link.path("holdingsSkipped").asInt()).isEqualTo(2);
        // The checking account's row and the sale's deposit are both there.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE account_id = ?",
                                Long.class,
                                linked.checking()))
                .isEqualTo(2);
    }

    /** The same, for undoing the sale: it too holds the investment, then the account. */
    @Test
    @Timeout(180)
    void undoing_a_sale_during_a_sync_and_the_sync_both_finish() throws Exception {
        Household household = seedHousehold();
        Linked linked = checkingBesideABrokerage(household);
        ok(
                household
                        .owner()
                        .post(
                                "/api/assets/" + linked.investment() + "/sale",
                                "{\"amount\":\"12500.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\"}"
                                        .formatted(today(), linked.checking())));
        forgetQuota();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        ApiResponse undone;
        ApiResponse synced;
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            lockAccount(holder, linked.checking());
            Future<ApiResponse> undoing =
                    pool.submit(
                            () ->
                                    household
                                            .owner()
                                            .delete(
                                                    "/api/assets/"
                                                            + linked.investment()
                                                            + "/sale"));
            awaitAccountWaiters(1);
            Future<ApiResponse> syncing =
                    pool.submit(() -> syncNow(household.owner(), linked.connection()));
            awaitAccountWaiters(2);
            holder.commit();
            undone = undoing.get(60, TimeUnit.SECONDS);
            synced = syncing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(synced.status()).as(synced.body()).isEqualTo(200);
        assertThat(connection(household.owner()).path("investments").get(0).path("flag").asString())
                .isEqualTo("NOT_RECORDED");
    }

    @Test
    void a_later_sync_that_records_holdings_without_a_balance_clears_not_recorded() {
        Household household = seedHousehold();
        Bank bank = brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        // As a sync that could not get the investment's rows left it.
        jdbc.update("UPDATE bank_investment_links SET flag = 'NOT_RECORDED'");
        assertThat(connection(household.owner()).path("investments").get(0).path("flag").asString())
                .isEqualTo("NOT_RECORDED");

        // The bank sends holdings and no usable balance.
        bank.balance = "n/a";
        forgetQuota();
        ok(syncNow(household.owner(), connection));

        JsonNode link = connection(household.owner()).path("investments").get(0);
        assertThat(link.path("flag").isNull()).isTrue();
        assertThat(link.path("holdingsRead").asInt()).isEqualTo(2);
    }

    @Test
    void linking_an_investment_valued_from_its_holdings_hands_its_value_to_the_bank() {
        Household household = seedHousehold();
        brokerage();
        UUID asset =
                UUID.fromString(
                        ok(household
                                        .owner()
                                        .post(
                                                "/api/assets",
                                                """
                                                {"name":"Mine","kind":"INVESTMENT",
                                                 "valuation":"HOLDINGS","currency":"USD"}
                                                """))
                                .stringField("id"));
        ok(
                household
                        .owner()
                        .post(
                                "/api/assets/" + asset + "/positions",
                                "{\"symbol\":\"VTI\",\"type\":\"FUND\",\"quantity\":\"1\",\"price\":\"1\"}"));
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);

        ok(save(household.owner(), connection, investInto("b1", asset)));

        ApiResponse investment = ok(household.owner().get("/api/assets/" + asset));
        assertThat(investment.stringField("valuation")).isEqualTo("MANUAL");
        assertThat(investment.stringField("value")).isEqualTo("12000.5000");
        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + asset,
                                "{\"valuation\":\"HOLDINGS\",\"version\":%d}"
                                        .formatted(investment.numberField("version")));
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("investment-bank-valued");
        // A typed position on a bank-valued investment does not take the value back.
        ok(
                household
                        .owner()
                        .post(
                                "/api/assets/" + asset + "/positions",
                                "{\"symbol\":\"AAPL\",\"type\":\"STOCK\",\"quantity\":\"1\"}"));
        assertThat(ok(household.owner().get("/api/assets/" + asset)).stringField("valuation"))
                .isEqualTo("MANUAL");
    }

    @Test
    void unlinking_keeps_every_value_and_position_and_only_an_owner_may() {
        Household household = seedHousehold();
        brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        UUID asset = investmentOf("b1");
        UUID link = jdbc.queryForObject("SELECT id FROM bank_investment_links", UUID.class);

        assertThat(household.member().delete("/api/bank-investment-links/" + link).status())
                .isEqualTo(403);
        assertThat(household.viewer().delete("/api/bank-investment-links/" + link).status())
                .isEqualTo(403);
        assertThat(
                        household
                                .owner()
                                .delete("/api/bank-investment-links/" + UUID.randomUUID())
                                .status())
                .isEqualTo(404);
        assertThat(household.owner().delete("/api/bank-investment-links/" + link).status())
                .isEqualTo(204);

        assertThat(count("bank_investment_links")).isZero();
        ApiResponse investment = ok(household.owner().get("/api/assets/" + asset));
        assertThat(investment.stringField("value")).isEqualTo("12000.5000");
        assertThat(holdings(household.owner(), asset).path("positions")).hasSize(2);
    }

    @Test
    void a_bank_account_is_linked_once_to_an_account_or_an_investment() {
        Household household = seedHousehold();
        brokerage();
        bank("c1", "Current");
        UUID account = createAccount(household.owner(), "Current", null);
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);

        // One save, one of each, side by side.
        ok(
                save(
                        household.owner(),
                        connection,
                        link("c1", account, day(30)),
                        invest("b1", "Brokerage")));
        assertThat(count("bank_account_links")).isEqualTo(1);
        assertThat(count("bank_investment_links")).isEqualTo(1);
        long rows = rows(account);

        // The current account tracked as an investment instead: its account link goes, and the
        // rows it synced stay where they are.
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("c1", "Savings pot")));
        assertThat(count("bank_account_links")).isZero();
        assertThat(count("bank_investment_links")).isEqualTo(2);
        assertThat(rows(account)).isEqualTo(rows);

        // And back again: the investment link goes.
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, link("c1", account, null), skip("b1")));
        assertThat(count("bank_investment_links")).isZero();
        assertThat(count("bank_account_links")).isEqualTo(1);
    }

    @Test
    void the_same_investment_cannot_be_tracked_by_two_bank_accounts() {
        Household household = seedHousehold();
        brokerage();
        Bank second = bank("b2", "Brokerage 2");
        second.currency = "USD";
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        UUID asset = investmentOf("b1");
        listBankAccounts(household.owner(), connection);

        ApiResponse refused = save(household.owner(), connection, investInto("b2", asset));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("account-already-linked");
    }

    @Test
    void a_balance_below_zero_is_not_recorded_and_the_link_says_so() {
        Household household = seedHousehold();
        Bank bank = brokerage();
        bank.holdings = null;
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        UUID asset = investmentOf("b1");

        bank.balance = "-50.00";
        forgetQuota();
        ok(syncNow(household.owner(), connection));

        assertThat(connection(household.owner()).path("investments").get(0).path("flag").asString())
                .isEqualTo("NEGATIVE_BALANCE");
        assertThat(ok(household.owner().get("/api/assets/" + asset)).stringField("value"))
                .isEqualTo("12000.5000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT min(value) FROM asset_values WHERE asset_id = ?",
                                BigDecimal.class,
                                asset))
                .isEqualByComparingTo("12000.50");
    }

    @Test
    void a_member_lists_the_link_and_a_viewer_sees_it_but_neither_may_link() {
        Household household = seedHousehold();
        brokerage();
        UUID connection = connect(household.owner());
        listBankAccounts(household.owner(), connection);

        assertThat(save(household.member(), connection, invest("b1", "Brokerage")).status())
                .isEqualTo(403);
        assertThat(save(household.viewer(), connection, invest("b1", "Brokerage")).status())
                .isEqualTo(403);
        ok(save(household.owner(), connection, invest("b1", "Brokerage")));
        assertThat(connection(household.viewer()).path("investments")).hasSize(1);
        assertThat(today()).isNotBlank();
    }
}
