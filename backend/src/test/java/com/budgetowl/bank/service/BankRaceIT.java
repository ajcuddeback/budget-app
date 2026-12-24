package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiResponse;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * A sync held at the bank while something else changes what it was going to write to (rule 16,
 * control C5).
 */
class BankRaceIT extends BankTestBase {

    private record Race(Household home, UUID connection, UUID account, UUID other) {}

    private Race linked() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID other = createAccount(home.owner(), "Other", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        bank("b1", "Everyday").row("t1", daysAgo(2), "-9.00", "Racing");
        forgetQuota();
        return new Race(home, connection, account, other);
    }

    private ApiResponse duringASync(Race race, Runnable change) throws Exception {
        holdTheBank();
        CompletableFuture<ApiResponse> running =
                CompletableFuture.supplyAsync(
                        () -> syncNow(race.home().member(), race.connection()));
        awaitTheBank();
        var held = release;
        release = null;
        change.run();
        held.countDown();
        return running.get(30, TimeUnit.SECONDS);
    }

    private void assertNothingWritten(Race race) {
        assertThat(rows(race.account())).isZero();
        assertThat(rows(race.other())).isZero();
        assertThat(accountBalance(race.home().owner(), race.account()))
                .isEqualByComparingTo("100.00");
    }

    @Test
    void writesNothingAfterADisconnect() throws Exception {
        Race race = linked();

        duringASync(
                race,
                () -> race.home().owner().delete("/api/bank-connections/" + race.connection()));

        assertNothingWritten(race);
        assertThat(count("bank_connections")).isZero();
    }

    @Test
    void writesNothingAfterAnUnlink() throws Exception {
        Race race = linked();

        duringASync(
                race,
                () ->
                        race.home()
                                .owner()
                                .delete("/api/bank-account-links/" + linkOf(race.account())));

        assertNothingWritten(race);
    }

    @Test
    void writesNothingIntoEitherAccountAfterARelink() throws Exception {
        Race race = linked();
        listBankAccounts(race.home().owner(), race.connection());
        forgetQuota();

        duringASync(
                race,
                () ->
                        ok(
                                save(
                                        race.home().owner(),
                                        race.connection(),
                                        link("b1", race.other(), day(30)))));

        assertNothingWritten(race);
    }

    @Test
    void writesNothingAfterTheSyncFromDateMoves() throws Exception {
        Race race = linked();

        duringASync(
                race,
                () ->
                        ok(
                                race.home()
                                        .owner()
                                        .patch(
                                                "/api/bank-account-links/" + linkOf(race.account()),
                                                "{\"syncFrom\":\"" + day(1) + "\"}")));

        assertNothingWritten(race);
    }

    @Test
    void aStaleFailureLeavesTheReconnectedStateAlone() throws Exception {
        Race race = linked();
        accountsStatus = 403;

        duringASync(
                race,
                () ->
                        ok(
                                race.home()
                                        .owner()
                                        .put(
                                                "/api/bank-connections/"
                                                        + race.connection()
                                                        + "/credential",
                                                "{\"setupToken\":\"" + TOKEN + "\"}")));

        assertNothingWritten(race);
        assertThat(jdbc.queryForObject("SELECT status FROM bank_connections", String.class))
                .isEqualTo("OK");
    }

    @Test
    void refusesASecondSyncWhileOneHoldsTheConnection() throws Exception {
        Race race = linked();
        ApiResponse[] second = new ApiResponse[1];

        ApiResponse first =
                duringASync(
                        race, () -> second[0] = syncNow(race.home().owner(), race.connection()));

        assertThat(second[0].status()).isEqualTo(409);
        assertThat(second[0].stringField("code")).isEqualTo("sync-in-progress");
        assertThat(first.status()).isEqualTo(200);
        assertThat(rows(race.account())).isEqualTo(1);
        assertThat(accountBalance(race.home().owner(), race.account()))
                .isEqualByComparingTo("91.00");
    }

    @Test
    void aHandEnteredRowDeletedDuringASyncIsNotAskedAboutAndTheBanksRowIsWrittenOnce()
            throws Exception {
        Race race = linked();
        UUID typed = createTransaction(race.home().owner(), race.account(), day(3), "-9.00", null);

        ApiResponse synced =
                duringASync(
                        race,
                        () ->
                                assertThat(
                                                race.home()
                                                        .owner()
                                                        .delete("/api/transactions/" + typed)
                                                        .status())
                                        .isEqualTo(204));

        assertThat(synced.status()).as(synced.body()).isEqualTo(200);
        assertThat(count("bank_pending_matches")).as("nothing left to ask about").isZero();
        assertThat(rows(race.account())).isEqualTo(1);
        assertThat(accountBalance(race.home().owner(), race.account()))
                .isEqualByComparingTo("91.00");
    }

    @Test
    void aHandEnteredRowAddedDuringASyncIsAskedAboutRatherThanWrittenTwice() throws Exception {
        Race race = linked();

        ApiResponse synced =
                duringASync(
                        race,
                        () ->
                                createTransaction(
                                        race.home().owner(),
                                        race.account(),
                                        day(3),
                                        "-9.00",
                                        null));

        assertThat(synced.status()).as(synced.body()).isEqualTo(200);
        assertThat(count("bank_pending_matches")).as("Same one? is asked").isEqualTo(1);
        assertThat(rows(race.account())).as("only the hand-entered row").isEqualTo(1);
        assertThat(accountBalance(race.home().owner(), race.account()))
                .isEqualByComparingTo("91.00");
    }
}
