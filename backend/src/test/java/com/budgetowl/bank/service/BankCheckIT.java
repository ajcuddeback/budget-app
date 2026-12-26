package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every figure from the bank says when Budget Owl last reached it, apart from the bank's own date
 * for the figure, and the Banks page says when it will try next (#174, bank-connections.md rule
 * 33b). Against the in-process fake bridge.
 */
class BankCheckIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private JsonNode accountBank(Household home, UUID account) {
        return JSON.readTree(ok(home.viewer().get("/api/accounts/" + account)).body()).get("bank");
    }

    private JsonNode connection(Household home) {
        return JSON.readTree(ok(home.viewer().get("/api/bank-connections")).body())
                .path("content")
                .get(0);
    }

    private static boolean absent(JsonNode node) {
        return node.isNull() || node.isMissingNode();
    }

    private void lastTryFailed(UUID connection) {
        jdbc.update(
                "UPDATE bank_connections SET status = 'PROVIDER_DOWN',"
                        + " last_sync_at = last_success_at + interval '1 minute' WHERE id = ?",
                connection);
    }

    @Test
    void aLinkedAccountSaysItsLastCheckAndWhenTheLastTryFailed() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);

        JsonNode reached = accountBank(home, account);
        assertThat(reached.get("lastSyncedAt").asString()).isNotEmpty();
        assertThat(reached.get("checkFailing").asBoolean()).isFalse();

        lastTryFailed(connection);

        JsonNode failed = accountBank(home, account);
        assertThat(failed.get("checkFailing").asBoolean()).isTrue();
        assertThat(failed.get("lastSyncedAt").asString())
                .isEqualTo(reached.get("lastSyncedAt").asString());
    }

    @Test
    void aBankValuedInvestmentSaysItsLastCheckAndOnlyIt() {
        Household home = seedHousehold();
        Bank brokerage = bank("b1", "Brokerage 1234");
        brokerage.currency = "USD";
        brokerage.balance = "12000.50";
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        "{\"accountKey\":\""
                                + key("b1")
                                + "\",\"action\":\"INVEST\","
                                + "\"name\":\"Brokerage\"}"));
        forgetQuota();
        ok(syncNow(home.owner(), connection));
        UUID asset = jdbc.queryForObject("SELECT asset_id FROM bank_investment_links", UUID.class);
        UUID typed =
                UUID.fromString(
                        ok(home.owner()
                                        .post(
                                                "/api/assets",
                                                "{\"name\":\"House\",\"kind\":\"PROPERTY\",\"valuation\":\"MANUAL\","
                                                        + "\"value\":\"300000.00\","
                                                        + "\"valueAsOf\":\"2026-01-01\"}"))
                                .stringField("id"));

        JsonNode check =
                JSON.readTree(ok(home.viewer().get("/api/assets/" + asset)).body())
                        .get("bankCheck");
        assertThat(check.get("checkedAt").asString()).isNotEmpty();
        assertThat(check.get("failing").asBoolean()).isFalse();
        assertThat(
                        absent(
                                JSON.readTree(ok(home.viewer().get("/api/assets/" + typed)).body())
                                        .path("bankCheck")))
                .isTrue();

        lastTryFailed(connection);

        assertThat(
                        JSON.readTree(ok(home.viewer().get("/api/assets/" + asset)).body())
                                .get("bankCheck")
                                .get("failing")
                                .asBoolean())
                .isTrue();
    }

    @Test
    void theNextCheckIsSixHoursAfterTheLastTryAndNoneOnceTheSwitchIsOff() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        connectAndLink(home.owner(), "b1", account);

        JsonNode linked = connection(home);
        Instant lastTry = Instant.parse(linked.get("lastSyncAt").asString());
        assertThat(Instant.parse(linked.get("nextCheckAt").asString()))
                .isEqualTo(lastTry.plus(Duration.ofHours(6)));

        jdbc.update("UPDATE instance_settings SET bank_connections_enabled = false WHERE id = 1");

        assertThat(absent(connection(home).path("nextCheckAt"))).isTrue();
    }

    @Test
    void aCheckOverdueIsDueNowAndOneSimpleFinHeldBackWaitsForIt() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        jdbc.update(
                "UPDATE bank_connections SET last_sync_at = now() - interval '7 hours' WHERE id = ?",
                connection);

        Instant overdue = Instant.parse(connection(home).get("nextCheckAt").asString());
        assertThat(overdue)
                .isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(60));

        Instant waiting =
                Instant.now()
                        .plus(Duration.ofHours(20))
                        .truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        jdbc.update(
                "UPDATE bank_connections SET status = 'RATE_LIMITED', rate_limited_until = ?"
                        + " WHERE id = ?",
                java.sql.Timestamp.from(waiting),
                connection);

        assertThat(Instant.parse(connection(home).get("nextCheckAt").asString()))
                .isEqualTo(waiting);
    }

    @Test
    void aConnectionThatNeedsReconnectingHasNoNextCheck() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        jdbc.update(
                "UPDATE bank_connections SET status = 'NEEDS_RECONNECT' WHERE id = ?", connection);

        assertThat(absent(connection(home).path("nextCheckAt"))).isTrue();
        assertThat(accountBank(home, account).get("checkFailing").asBoolean()).isTrue();
    }

    /** A brokerage tracked as a new investment, and a checking account, on one connection. */
    private record Linked(UUID connection, UUID account, UUID asset) {}

    private Linked linkBoth(Household home, ApiClient by) {
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        Bank brokerage = bank("b2", "Brokerage 1234");
        brokerage.currency = "USD";
        brokerage.balance = "12000.50";
        UUID connection = connect(by);
        listBankAccounts(by, connection);
        ok(
                save(
                        by,
                        connection,
                        link("b1", account, day(30)),
                        "{\"accountKey\":\""
                                + key("b2")
                                + "\",\"action\":\"INVEST\","
                                + "\"name\":\"Brokerage\"}"));
        UUID asset = jdbc.queryForObject("SELECT asset_id FROM bank_investment_links", UUID.class);
        return new Linked(connection, account, asset);
    }

    /** What every screen would say: the account, the investment and the Banks page. */
    private void allSay(Household home, Linked linked, boolean failing, String status) {
        assertThat(accountBank(home, linked.account()).get("checkFailing").asBoolean())
                .as("account")
                .isEqualTo(failing);
        assertThat(
                        JSON.readTree(ok(home.viewer().get("/api/assets/" + linked.asset())).body())
                                .get("bankCheck")
                                .get("failing")
                                .asBoolean())
                .as("investment")
                .isEqualTo(failing);
        assertThat(connection(home).get("status").asString()).as("Banks").isEqualTo(status);
    }

    @Test
    void anOwnerWhoLostTheRoleFailsEveryFigureAsBanksSaysWhileTheStoredStateIsStillOk() {
        Household home = seedHousehold();
        promote(home, "OWNER");
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);
        Linked linked = linkBoth(home, second);
        allSay(home, linked, false, "OK");

        promote(home, "MEMBER");
        // Nothing has stored the suspension yet: only the live state knows.
        jdbc.update("UPDATE bank_connections SET status = 'OK', suspend_reason = NULL");

        allSay(home, linked, true, "SUSPENDED");
    }

    @Test
    void aMissingKeyFailsEveryFigureAsBanksSaysWhileTheStoredStateIsStillOk() {
        Household home = seedHousehold();
        Linked linked = linkBoth(home, home.owner());
        allSay(home, linked, false, "OK");

        KEYS.current = wrongKey();
        try {
            assertThat(jdbc.queryForObject("SELECT status FROM bank_connections", String.class))
                    .isEqualTo("OK");
            allSay(home, linked, true, "KEY_UNAVAILABLE");
        } finally {
            KEYS.current = KEY;
        }
    }

    @Test
    void aRestoredDatabaseFailsEveryFigureAsBanksSaysAndNoReadMakesAMarker() {
        Household home = seedHousehold();
        Linked linked = linkBoth(home, home.owner());
        allSay(home, linked, false, "OK");

        jdbc.update("DELETE FROM instance_restore_marker");

        allSay(home, linked, true, "SUSPENDED");
        assertThat(count("instance_restore_marker")).as("reads never make the marker").isZero();
        assertThat(syncNow(home.owner(), linked.connection()).stringField("code"))
                .isEqualTo("connection-suspended");

        ok(home.owner().post("/api/bank-connections/" + linked.connection() + "/resume", "{}"));

        assertThat(count("instance_restore_marker")).isOne();
        forgetQuota();
        ok(syncNow(home.owner(), linked.connection()));
        allSay(home, linked, false, "OK");
    }

    @Test
    void aPhoneReadsTheInvestmentsCheckWithItsBearerToken() {
        Household home = seedHousehold();
        Linked linked = linkBoth(home, home.owner());
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");

        JsonNode check =
                JSON.readTree(ok(phone.get("/api/assets/" + linked.asset())).body())
                        .get("bankCheck");

        assertThat(check.get("checkedAt").asString()).isNotEmpty();
        assertThat(check.get("failing").asBoolean()).isFalse();
    }

    private void promote(Household home, String role) {
        ok(
                home.owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"" + role + "\"}"));
    }

    /**
     * A well-formed 32-byte key that is not the instance's, built here so no key-like literal sits
     * in the source.
     */
    private static String wrongKey() {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) 0x5a);
        String key = Base64.getEncoder().encodeToString(bytes);
        if (key.equals(KEY)) {
            throw new IllegalStateException("the wrong key must differ from the instance key");
        }
        return key;
    }
}
