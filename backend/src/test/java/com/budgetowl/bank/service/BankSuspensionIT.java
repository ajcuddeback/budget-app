package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A credential stops being used when its standing is in doubt (rules 4a and 4b, C3 and C4). */
class BankSuspensionIT extends BankTestBase {

    @Autowired private BankSyncJob job;

    private record Linked(Household home, ApiClient second, UUID connection, UUID account) {}

    /** A connection made by a second owner, whom the first can demote or remove. */
    private Linked linkedBySecondOwner() {
        Household home = seedHousehold();
        role("OWNER", home);
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(second, "b1", account);
        return new Linked(home, second, connection, account);
    }

    private void role(String role, Household home) {
        ok(
                home.owner()
                        .patch(
                                "/api/households/current/members/" + membershipIdOf(MEMBER_EMAIL),
                                "{\"role\":\"" + role + "\"}"));
    }

    private void assertNeverAsksAgain(Household home, UUID connection) {
        int asked = FAKE.requests.size();
        jdbc.update("UPDATE bank_connections SET last_sync_at = NULL");
        forgetQuota();
        job.runDueWork();
        ApiResponse refused = syncNow(home.owner(), connection);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("connection-suspended");
        assertThat(FAKE.requests).hasSize(asked);
        assertThat(ok(home.owner().get("/api/bank-connections")).stringField("status"))
                .isEqualTo("SUSPENDED");
    }

    @Test
    void suspendsWhenItsOwnerIsDemotedAndStaysSuspendedWhenTheRoleReturns() {
        Linked linked = linkedBySecondOwner();

        role("MEMBER", linked.home());
        role("OWNER", linked.home());

        assertNeverAsksAgain(linked.home(), linked.connection());
        ApiResponse resume =
                linked.home()
                        .owner()
                        .post("/api/bank-connections/" + linked.connection() + "/resume", "{}");
        assertThat(resume.stringField("code")).isEqualTo("connection-suspended");
    }

    @Test
    void suspendsWhenItsOwnerIsRemovedAndAnotherOwnerMayTakeItOver() {
        Linked linked = linkedBySecondOwner();
        assertThat(
                        linked.home()
                                .owner()
                                .delete(
                                        "/api/households/current/members/"
                                                + membershipIdOf(MEMBER_EMAIL))
                                .status())
                .isEqualTo(204);
        assertNeverAsksAgain(linked.home(), linked.connection());

        acknowledge(linked.home().owner());
        ApiResponse taken =
                ok(
                        linked.home()
                                .owner()
                                .put(
                                        "/api/bank-connections/"
                                                + linked.connection()
                                                + "/credential",
                                        "{\"setupToken\":\"" + TOKEN + "\"}"));

        assertThat(taken.stringField("status")).isEqualTo("OK");
        assertThat(taken.body()).contains("\"mine\":true");
        assertThat(count("bank_account_links")).isEqualTo(1);
    }

    @Test
    void suspendsWhenItsOwnerIsDeactivatedByAnyPathAndAnotherOwnerMayDeleteIt() {
        Linked linked = linkedBySecondOwner();
        jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", userIdOf(MEMBER_EMAIL));

        assertNeverAsksAgain(linked.home(), linked.connection());

        assertThat(
                        linked.home()
                                .owner()
                                .delete("/api/bank-connections/" + linked.connection())
                                .status())
                .isEqualTo(204);
    }

    @Test
    void suspendsAfterARestoreUntilAnOwnerResumes() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-2.00", "After restore");
        // What a restore from deploy/backup.sh leaves: the table, without its row.
        jdbc.update("DELETE FROM instance_restore_marker");

        assertNeverAsksAgain(home, connection);
        assertThat(ok(home.owner().get("/api/bank-connections")).stringField("suspendReason"))
                .isEqualTo("RESTORED");

        ok(home.owner().post("/api/bank-connections/" + connection + "/resume", "{}"));
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("98.00");
        assertThat(ok(home.owner().get("/api/admin/bank-connections/events")).body())
                .contains("SUSPENDED", "RESUMED");
    }
}
