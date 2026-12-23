package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A brokerage tracked as an investment (#99, bank-connections.md rule 32a): every sync records the
 * bank's balance as the investment's value and fills its positions from the bank's holdings, and no
 * ledger row is ever written. Against the in-process fake bridge.
 */
class BankInvestmentIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String TODAY = LocalDate.now(ZoneOffset.UTC).toString();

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
        assertThat(TODAY).isNotBlank();
    }
}
