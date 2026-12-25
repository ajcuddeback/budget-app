package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiResponse;
import com.budgetowl.bank.domain.BankKeys;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** A server whose key is not the one a credential was sealed with (rules 1, 3b and 3c). */
class BankKeyIT extends BankTestBase {

    private static final String NEW = "enl4d3Z1dHNycXBvbm1sa2ppaGdmZWRjYmE5ODc2NTQ=";

    @Autowired private BankKeyRotation rotation;
    @Autowired private BankSyncJob job;

    @Test
    void keepsTheCredentialUnderAWrongKeyAndResumesWhenTheRightOneReturns() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        byte[] sealed = secret();
        int asked = FAKE.requests.size();

        KEYS.current = NEW;
        forgetQuota();
        jdbc.update("UPDATE bank_connections SET last_sync_at = NULL");
        job.runDueWork();
        assertThat(rotation.rotate()).isZero();

        assertThat(ok(home.owner().get("/api/bank-connections")).stringField("status"))
                .isEqualTo("KEY_UNAVAILABLE");
        ApiResponse refused = syncNow(home.owner(), connection);
        assertThat(refused.stringField("code")).isEqualTo("connections-not-configured");
        assertThat(FAKE.requests).hasSize(asked);
        assertThat(secret()).isEqualTo(sealed);

        KEYS.current = KEY;
        bank("b1", "Everyday").row("t1", daysAgo(1), "-1.00", "Back");
        job.runDueWork();

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("99.00");
        assertThat(ok(home.owner().get("/api/bank-connections")).stringField("status"))
                .isEqualTo("OK");
    }

    @Test
    void rotatesEachRowOnceAndDisconnectsWithoutAnyKey() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        byte[] sealed = secret();

        KEYS.current = NEW;
        KEYS.previous = KEY;
        assertThat(rotation.rotate()).isEqualTo(1);
        assertThat(rotation.rotate()).isZero();
        assertThat(secret()).isNotEqualTo(sealed);
        KEYS.previous = "";
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        KEYS.current = "";
        ApiResponse status = ok(home.owner().get("/api/bank-connections/status"));
        assertThat(status.body()).contains("\"configured\":false");
        ApiResponse refused =
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}");
        assertThat(refused.stringField("code")).isEqualTo("connections-not-configured");
        int asked = FAKE.requests.size();
        job.runDueWork();
        assertThat(FAKE.requests).hasSize(asked);
        assertThat(home.owner().delete("/api/bank-connections/" + connection).status())
                .isEqualTo(204);
    }

    @Test
    void hashesEachPartSeparately() {
        assertThat(BankKeys.sha256("ab", "c")).isNotEqualTo(BankKeys.sha256("a", "bc"));
        assertThat(BankKeys.externalId(new UUID(1, 2), "a", "t")).matches("sfin1:[0-9a-f]{64}");
    }

    private byte[] secret() {
        return jdbc.queryForObject("SELECT secret FROM bank_connections", byte[].class);
    }
}
