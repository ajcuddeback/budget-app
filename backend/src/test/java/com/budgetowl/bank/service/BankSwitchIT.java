package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The administrator's bank connections switch (#158, ADR-0077): only the administrator moves it, on
 * needs a usable key, and while it is off nothing talks to the bank (linking, Sync now, the
 * schedule) while every connection, link and synced row is kept and still readable.
 */
class BankSwitchIT extends BankTestBase {

    @Autowired private BankSyncJob job;

    private static String patch(boolean on, long version) {
        return "{\"bankConnectionsEnabled\":%s,\"version\":%d}".formatted(on, version);
    }

    private static long version(ApiClient admin) {
        return ok(admin.get("/api/admin/settings")).numberField("version");
    }

    private void switchOff() {
        jdbc.update("UPDATE instance_settings SET bank_connections_enabled = false WHERE id = 1");
    }

    private boolean switchedOn() {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "SELECT bank_connections_enabled FROM instance_settings", Boolean.class));
    }

    @Test
    void the_administrator_sees_the_switch_and_system_health_where_the_key_comes_from() {
        Household home = seedHousehold();
        switchOff();

        ApiResponse settings = ok(home.owner().get("/api/admin/settings"));

        assertThat(settings.body())
                .contains("\"bankConnectionsEnabled\":false")
                .contains("\"bankConnectionsConfigured\":true")
                .doesNotContain("KeySource")
                .doesNotContain(KEY);
        ApiResponse health = ok(home.owner().get("/api/admin/health"));
        assertThat(health.stringField("connectionsKeySource")).isEqualTo("ENVIRONMENT");
        assertThat(health.body()).doesNotContain(KEY);
    }

    @Test
    void the_administrator_turns_it_on_and_off_in_a_browser_session_and_on_the_phone() {
        Household home = seedHousehold();
        switchOff();

        ApiResponse on =
                home.owner().patch("/api/admin/settings", patch(true, version(home.owner())));
        assertThat(on.status()).isEqualTo(200);
        assertThat(on.body()).contains("\"bankConnectionsEnabled\":true");
        assertThat(switchedOn()).isTrue();
        assertThat(ok(home.member().get("/api/bank-connections/status")).body())
                .contains("\"enabled\":true");

        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone").withoutCsrfToken();
        ApiResponse off = phone.patch("/api/admin/settings", patch(false, version(phone)));
        assertThat(off.status()).isEqualTo(200);
        assertThat(off.body()).contains("\"bankConnectionsEnabled\":false");
        assertThat(switchedOn()).isFalse();
    }

    @Test
    void a_browser_session_without_the_csrf_token_cannot_move_it() {
        Household home = seedHousehold();
        switchOff();
        long version = version(home.owner());

        ApiResponse refused =
                home.owner().withoutCsrfToken().patch("/api/admin/settings", patch(true, version));

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(switchedOn()).isFalse();
    }

    @Test
    void nobody_but_the_administrator_can_move_it_in_a_session_or_with_a_phone_token() {
        Household home = seedHousehold();
        acceptInvitation(
                invite(home.owner(), "second@example.com", "OWNER"),
                "Bea",
                "bea-example-passphrase");
        long version = version(home.owner());
        List<ApiClient> refused =
                List.of(
                        signIn("second@example.com", "bea-example-passphrase"),
                        home.member(),
                        home.viewer(),
                        mobile("second@example.com", "bea-example-passphrase", "Bea's phone"),
                        mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone"),
                        mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone"));

        for (ApiClient caller : refused) {
            ApiResponse off = caller.patch("/api/admin/settings", patch(false, version));
            assertThat(off.status()).isEqualTo(403);
            assertThat(off.stringField("code")).isEqualTo("not-instance-admin");
            assertThat(caller.get("/api/admin/settings").status()).isEqualTo(403);
        }
        assertThat(switchedOn()).isTrue();
    }

    @Test
    void it_cannot_be_turned_on_without_a_usable_key_and_says_why() {
        Household home = seedHousehold();
        switchOff();
        KEYS.current = "";

        ApiResponse on =
                home.owner().patch("/api/admin/settings", patch(true, version(home.owner())));

        assertThat(on.status()).isEqualTo(422);
        assertThat(on.stringField("code")).isEqualTo("bank-connections-no-key");
        assertThat(on.body()).contains("bankConnectionsEnabled");
        assertThat(switchedOn()).isFalse();
        assertThat(ok(home.owner().get("/api/admin/settings")).body())
                .contains("\"bankConnectionsConfigured\":false");
        // Off is always allowed.
        assertThat(
                        home.owner()
                                .patch("/api/admin/settings", patch(false, version(home.owner())))
                                .status())
                .isEqualTo(200);
    }

    @Test
    void a_list_kept_from_minutes_ago_is_refused_too_while_off() {
        // The kept list (rule 15c) is shown without asking the bank, so it needs its own check.
        Household home = seedHousehold();
        bank("b1", "Everyday").row("t1", daysAgo(2), "-12.50", "Corner shop");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        String kept = "/api/bank-connections/" + connection + "/provider-accounts";
        assertThat(home.owner().post(kept, "{}").status()).isEqualTo(200);
        int asked = FAKE.requests.size();

        switchOff();
        ApiResponse refused = home.owner().post(kept, "{}");
        // Looked up within the household first: an id that isn't this household's stays 404.
        ApiResponse foreign =
                home.owner()
                        .post(
                                "/api/bank-connections/" + UUID.randomUUID() + "/provider-accounts",
                                "{}");

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("bank-connections-off");
        assertThat(foreign.status()).as(foreign.body()).isEqualTo(404);
        assertThat(FAKE.requests).hasSize(asked);
    }

    @Test
    void while_off_nothing_asks_the_bank_and_everything_already_synced_stays() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(2), "-12.50", "Corner shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        BigDecimal before = accountBalance(home.owner(), account);
        long rowsBefore = rows(account);
        assertThat(rowsBefore).isPositive();
        switchOff();
        forgetQuota();
        jdbc.update("UPDATE bank_connections SET last_sync_at = NULL");
        bank("b1", "Everyday").row("t2", daysAgo(1), "-3.00", "Not fetched");
        int asked = FAKE.requests.size();

        // The status says off, for every member; the connection is still listed, held.
        assertThat(ok(home.viewer().get("/api/bank-connections/status")).body())
                .contains("\"enabled\":false")
                .contains("\"configured\":true");
        assertThat(
                        ok(home.member().get("/api/bank-connections"))
                                .stringField("syncNowBlockedReason"))
                .isEqualTo("bank-connections-off");

        // Every call that would talk to the bank is refused with the one code.
        for (ApiResponse refused :
                List.of(
                        syncNow(home.member(), connection),
                        syncNow(home.owner(), connection),
                        home.owner()
                                .post(
                                        "/api/bank-connections/"
                                                + connection
                                                + "/provider-accounts",
                                        "{}"),
                        save(home.owner(), connection, link("b1", account, day(30))),
                        home.owner()
                                .post(
                                        "/api/bank-connections",
                                        "{\"setupToken\":\"" + TOKEN + "\"}"),
                        home.owner()
                                .put(
                                        "/api/bank-connections/" + connection + "/credential",
                                        "{\"setupToken\":\"" + TOKEN + "\"}"),
                        home.owner().post("/api/bank-connections/" + connection + "/resume", "{}"),
                        home.owner()
                                .post(
                                        "/api/bank-connections/acknowledgement",
                                        "{\"textVersion\":1}"))) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("bank-connections-off");
        }

        // The schedule skips: System health shows the job as Off.
        job.runDueWork();
        assertThat(job.enabled()).isFalse();
        assertThat(ok(home.owner().get("/api/admin/health")).body())
                .containsPattern("\"key\":\"BANK_SYNC\"[^}]*\"lastResult\":\"SKIPPED\"");

        assertThat(FAKE.requests).hasSize(asked);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo(before);
        assertThat(rows(account)).isEqualTo(rowsBefore);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_connections", Long.class))
                .isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_account_links", Long.class))
                .isOne();

        // Back on, the same connection syncs again, without reconnecting.
        ok(home.owner().patch("/api/admin/settings", patch(true, version(home.owner()))));
        job.runDueWork();

        assertThat(FAKE.requests).hasSizeGreaterThan(asked);
        assertThat(accountBalance(home.owner(), account))
                .isEqualByComparingTo(before.subtract(new BigDecimal("3.00")));
    }

    @Test
    void while_off_another_households_connection_is_404_never_the_off_code() {
        Household home = seedHousehold();
        // Not this household's: an instance holds one household (ADR-0026, enforced by
        // uq_households_singleton), so another household's id is any id that is not one of ours,
        // as BankAccessIT has it. The lookup comes before the switch, so it is 404, never 409.
        UUID theirs = UUID.randomUUID();
        switchOff();
        int asked = FAKE.requests.size();

        for (ApiResponse refused :
                List.of(
                        syncNow(home.owner(), theirs),
                        syncNow(home.member(), theirs),
                        home.owner()
                                .put(
                                        "/api/bank-connections/" + theirs + "/credential",
                                        "{\"setupToken\":\"" + TOKEN + "\"}"),
                        home.owner()
                                .post(
                                        "/api/bank-connections/" + theirs + "/provider-accounts",
                                        "{}"),
                        home.owner()
                                .put(
                                        "/api/bank-connections/" + theirs + "/links",
                                        "{\"links\":[]}"),
                        home.owner().post("/api/bank-connections/" + theirs + "/resume", "{}"))) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        }
        assertThat(FAKE.requests).hasSize(asked);
    }

    @Test
    void while_off_an_owner_can_still_unlink_and_disconnect() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(2), "-12.50", "Corner shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        BigDecimal before = accountBalance(home.owner(), account);
        switchOff();

        assertThat(home.owner().delete("/api/bank-account-links/" + linkOf(account)).status())
                .isEqualTo(204);
        assertThat(home.owner().delete("/api/bank-connections/" + connection).status())
                .isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_connections", Long.class))
                .isZero();
        // The synced row stays, so the balance does too.
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo(before);
    }
}
