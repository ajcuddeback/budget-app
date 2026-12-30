package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Money moved to an investment and the bank's own row of it (#161, ADR-0079): recorded once,
 * whichever arrived first. A rule files the bank's row as it syncs.
 */
class BankInvestmentMoveIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private UUID investment(ApiClient owner, String value) {
        ApiResponse created =
                ok(
                        owner.post(
                                "/api/assets",
                                "{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":\"MANUAL\","
                                        + "\"currency\":\"GBP\",\"value\":\""
                                        + value
                                        + "\",\"valueAsOf\":\""
                                        + day(20)
                                        + "\"}"));
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse addMoney(ApiClient client, UUID asset, UUID account, String token) {
        return client.post(
                "/api/assets/" + asset + "/moves",
                "{\"kind\":\"CONTRIBUTION\",\"accountId\":\"%s\",\"amount\":\"500.00\",\"date\":\"%s\"%s}"
                        .formatted(
                                account,
                                day(1),
                                token == null ? "" : ",\"bankMatchToken\":\"" + token + "\""));
    }

    private static BigDecimal value(ApiClient client, UUID asset) {
        return new BigDecimal(ok(client.get("/api/assets/" + asset)).stringField("value"));
    }

    private static long needsACategory(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/transactions?uncategorised=true")).body())
                .get("totalElements")
                .asLong();
    }

    @Test
    void recorded_first_then_synced_is_asked_about_once_and_same_one_leaves_one_row() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", checking);
        UUID robo = investment(home.owner(), "1000.00");
        ok(addMoney(home.owner(), robo, checking, null));
        assertThat(accountBalance(home.owner(), checking)).isEqualByComparingTo("-400.00");

        bank("b1", "Everyday").row("t1", daysAgo(1), "-500.00", "RIVERBANK INVEST");
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(rows(checking)).as("held, not written").isEqualTo(1);
        JsonNode question =
                JSON.readTree(ok(home.owner().get("/api/bank-matches")).body())
                        .get("content")
                        .get(0);
        ok(
                home.owner()
                        .post(
                                "/api/bank-matches/" + question.get("id").asString() + "/answer",
                                "{\"answer\":\"SAME\",\"matchToken\":\""
                                        + question.get("matchToken").asString()
                                        + "\"}"));

        assertThat(rows(checking)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), checking)).isEqualByComparingTo("-400.00");
        assertThat(value(home.owner(), robo)).isEqualByComparingTo("1500.00");
        assertThat(count("investment_moves")).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT external_id LIKE 'sfin1:%' FROM transactions",
                                Boolean.class))
                .as("the recorded row is the bank's now")
                .isTrue();
    }

    @Test
    void same_one_moves_the_moves_value_entry_to_the_banks_day() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", checking);
        UUID robo = investment(home.owner(), "1000.00");
        ok(addMoney(home.owner(), robo, checking, null));
        assertThat(contributionDay()).isEqualTo(day(1));

        bank("b1", "Everyday").row("t1", daysAgo(3), "-500.00", "RIVERBANK INVEST");
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        JsonNode question =
                JSON.readTree(ok(home.owner().get("/api/bank-matches")).body())
                        .get("content")
                        .get(0);
        ok(
                home.owner()
                        .post(
                                "/api/bank-matches/" + question.get("id").asString() + "/answer",
                                "{\"answer\":\"SAME\",\"matchToken\":\""
                                        + question.get("matchToken").asString()
                                        + "\"}"));

        assertThat(jdbc.queryForObject("SELECT date FROM transactions", String.class))
                .as("the recorded row took the bank's day")
                .isEqualTo(day(3));
        assertThat(contributionDay()).as("and the value it moved went with it").isEqualTo(day(3));
        assertThat(value(home.owner(), robo)).isEqualByComparingTo("1500.00");
        assertThat(count("investment_moves")).isEqualTo(1);
    }

    private String contributionDay() {
        return jdbc.queryForObject(
                "SELECT value_as_of FROM asset_values WHERE source = 'CONTRIBUTION'", String.class);
    }

    @Test
    void a_rule_files_the_synced_row_and_adding_the_same_money_again_is_refused() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID robo = investment(home.owner(), "1000.00");
        ok(
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\"}"
                                        .formatted(robo)));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-500.00", "RIVERBANK INVEST");

        connectAndLink(home.owner(), "b1", checking);

        assertThat(rows(checking)).isEqualTo(1);
        assertThat(needsACategory(home.owner())).isZero();
        assertThat(value(home.owner(), robo)).isEqualByComparingTo("1500.00");
        assertThat(jdbc.queryForObject("SELECT filed_by FROM investment_moves", String.class))
                .isEqualTo("RULE");

        ApiResponse again = addMoney(home.owner(), robo, checking, null);

        assertThat(again.status()).as(again.body()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("investment-move-already-filed");
        assertThat(rows(checking)).isEqualTo(1);
        assertThat(value(home.owner(), robo)).isEqualByComparingTo("1500.00");
    }

    @Test
    void a_rule_that_would_take_an_investment_past_its_cap_leaves_the_row_and_the_sync_goes_on() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        ApiResponse created =
                ok(
                        home.owner()
                                .post(
                                        "/api/assets",
                                        "{\"name\":\"Whale\",\"kind\":\"INVESTMENT\","
                                                + "\"valuation\":\"HOLDINGS\",\"currency\":\"GBP\"}"));
        UUID whale = UUID.fromString(created.stringField("id"));
        ok(
                home.owner()
                        .post(
                                "/api/assets/" + whale + "/positions",
                                "{\"symbol\":\"BRK.A\",\"type\":\"STOCK\",\"quantity\":\"99999999\","
                                        + "\"date\":\"%s\",\"price\":\"10000\"}"
                                                .formatted(day(10))));
        ok(
                home.owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"riverbank\",\"investmentId\":\"%s\"}"
                                        .formatted(whale)));
        bank("b1", "Everyday")
                .row("t1", daysAgo(1), "-100000000.00", "RIVERBANK INVEST")
                .row("t2", daysAgo(1), "-4.00", "Coffee");

        connectAndLink(home.owner(), "b1", checking);

        assertThat(rows(checking)).as("the sync was not rolled back").isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_moves", Long.class))
                .as("past the cap, the rule leaves it")
                .isZero();
        assertThat(needsACategory(home.owner())).isEqualTo(2);
        assertThat(value(home.owner(), whale)).isEqualByComparingTo("999999990000");
    }

    @Test
    void the_banks_row_is_used_instead_of_recording_one_and_undo_leaves_it() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID robo = investment(home.owner(), "1000.00");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-500.00", "RIVERBANK INVEST");
        connectAndLink(home.owner(), "b1", checking);
        JsonNode candidates =
                JSON.readTree(
                                ok(home.owner()
                                                .post(
                                                        "/api/bank-candidates",
                                                        "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"-500.00\",\"date\":\"%s\"}]}"
                                                                .formatted(checking, day(1))))
                                        .body())
                        .get("legs")
                        .get(0)
                        .get("candidates");
        assertThat(candidates).hasSize(1);

        ApiResponse used =
                ok(
                        addMoney(
                                home.owner(),
                                robo,
                                checking,
                                candidates.get(0).get("token").asString()));

        assertThat(used.body()).contains("\"recordedTransaction\":false");
        assertThat(used.body()).contains("\"fromBank\":true");
        assertThat(rows(checking)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), checking)).isEqualByComparingTo("-400.00");
        assertThat(needsACategory(home.owner())).isZero();

        ok(home.owner().delete("/api/assets/" + robo + "/moves/" + used.stringField("id")));

        assertThat(rows(checking)).as("the bank's row stays").isEqualTo(1);
        assertThat(needsACategory(home.owner())).isEqualTo(1);
        assertThat(value(home.owner(), robo)).isEqualByComparingTo("1000.00");
    }
}
