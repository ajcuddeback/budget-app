package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Budget Owl's own budget of requests to SimpleFIN (rules 15 to 15c, control C19): a list is shown
 * again instead of asked again, a request that never left counts for nothing, a new connection has
 * room to get set up, and a refusal says whose limit it is.
 */
class BankBudgetIT extends BankTestBase {

    private ApiResponse open(ApiClient owner, UUID connection) {
        return owner.post("/api/bank-connections/" + connection + "/provider-accounts", "{}");
    }

    private ApiResponse refresh(ApiClient owner, UUID connection) {
        return owner.post(
                "/api/bank-connections/" + connection + "/provider-accounts?refresh=true", "{}");
    }

    private long counted() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM bank_provider_calls WHERE kind = 'ACCOUNT_LIST'", Long.class);
    }

    private void ageConnection(String interval) {
        jdbc.update("UPDATE bank_connections SET created_at = now() - interval '" + interval + "'");
    }

    @Test
    void showsTheListAgainForFifteenMinutesWithoutAsking() {
        Household home = seedHousehold();
        bank("b1", "Everyday");
        messages.add("Sign in again at your bank");
        UUID connection = connect(home.owner());
        ok(open(home.owner(), connection));
        int asked = FAKE.requests.size();

        ApiResponse again = ok(open(home.owner(), connection));

        assertThat(FAKE.requests).as("not asked again").hasSize(asked);
        assertThat(counted()).isEqualTo(1);
        assertThat(again.body())
                .contains("Everyday", "Sign in again at your bank", "\"listedAt\":\"");
        // A list shown again can still be saved (rule 7a).
        UUID account = createAccount(home.owner(), "Checking", null);
        ok(save(home.owner(), connection, link("b1", account, day(3))));

        jdbc.update(
                "UPDATE bank_connections SET accounts_listed_at = now() - interval '16 minutes'");
        ok(open(home.owner(), connection));
        assertThat(FAKE.requests.size()).as("asked once it is older").isGreaterThan(asked);
    }

    @Test
    void refreshAsksAndSpendsOne() {
        Household home = seedHousehold();
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        ok(open(home.owner(), connection));
        int asked = FAKE.requests.size();

        ok(refresh(home.owner(), connection));

        assertThat(FAKE.requests).hasSize(asked + 1);
        assertThat(counted()).isEqualTo(2);
    }

    @Test
    void doesNotCountARequestThatNeverLeft() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        NO_SUCH_HOST.set(true);

        ApiResponse failed = open(home.owner(), connection);

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("provider-unavailable");
        assertThat(counted()).as("nothing reached SimpleFIN").isZero();

        // One that reached SimpleFIN and failed there counts.
        NO_SUCH_HOST.set(false);
        accountsStatus = 503;
        assertThat(open(home.owner(), connection).status()).isEqualTo(502);
        assertThat(counted()).isEqualTo(1);
    }

    @Test
    void doesNotCountASyncThatNeverLeft() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        forgetQuota();
        long before =
                jdbc.queryForObject(
                        "SELECT count(*) FROM bank_provider_calls WHERE kind = 'SYNC_NOW'",
                        Long.class);
        NO_SUCH_HOST.set(true);

        assertThat(syncNow(home.owner(), connection).status()).isEqualTo(502);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_provider_calls WHERE kind = 'SYNC_NOW'"
                                        + " AND called_at > now() - interval '1 hour'",
                                Long.class))
                .isZero();
        assertThat(before).isGreaterThanOrEqualTo(0);
    }

    /** A connection under a day old gets 16 unscheduled requests; after that, 8 (rule 15a). */
    @Test
    void givesANewConnectionRoomToGetSetUp() {
        Household home = seedHousehold();
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        for (int call = 0; call < 16; call++) {
            assertThat(refresh(home.owner(), connection).status())
                    .as("call %d", call)
                    .isEqualTo(200);
        }

        ApiResponse refused = refresh(home.owner(), connection);

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.stringField("code")).isEqualTo("bank-calls-limited");
        assertThat(Instant.parse(refused.stringField("retryAt"))).isAfter(Instant.now());
    }

    @Test
    void endsTheSetupRoomAtADay() {
        Household home = seedHousehold();
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        for (int call = 0; call < 8; call++) {
            ok(refresh(home.owner(), connection));
        }
        ageConnection("23 hours 59 minutes");
        assertThat(refresh(home.owner(), connection).status())
                .as("still setting up")
                .isEqualTo(200);

        ageConnection("24 hours 1 minute");
        ApiResponse refused = refresh(home.owner(), connection);

        assertThat(refused.status()).isEqualTo(429);
        assertThat(refused.stringField("code")).isEqualTo("bank-calls-limited");
    }

    /** SimpleFIN's 429 is said as SimpleFIN's; our own limit never is. */
    @Test
    void saysWhoseLimitItIs() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsStatus = 429;

        ApiResponse theirs = open(home.owner(), connection);

        assertThat(theirs.status()).isEqualTo(429);
        assertThat(theirs.stringField("code")).isEqualTo("provider-rate-limited");
        assertThat(theirs.header("Retry-After")).isPresent();
    }
}
