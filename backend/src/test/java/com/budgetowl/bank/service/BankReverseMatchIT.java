package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The bank's row arrived first, and the same money was then recorded another way (rule 22a). */
class BankReverseMatchIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private record Synced(Household home, UUID account, UUID connection, UUID bankRow) {}

    private Synced synced() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Grocer");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        UUID row = jdbc.queryForObject("SELECT id FROM transactions", UUID.class);
        return new Synced(home, account, connection, row);
    }

    @Test
    void asksWhenARowIsTypedAfterTheBanksOwnAndSameOneLeavesOne() {
        Synced synced = synced();

        UUID typed =
                createTransaction(synced.home().member(), synced.account(), day(2), "-12.00", null);

        assertThat(balance(synced.home().owner(), synced.account())).isEqualByComparingTo("76.00");
        JsonNode question = onlyQuestion(synced.home().owner());
        assertThat(question.get("bankRowId").asString()).isEqualTo(synced.bankRow().toString());
        assertThat(question.get("match").get("transactionId").asString())
                .isEqualTo(typed.toString());

        answer(synced.home().member(), question, "SAME");

        assertThat(balance(synced.home().owner(), synced.account())).isEqualByComparingTo("88.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT id::text || ' ' || date::text FROM transactions"
                                        + " WHERE external_id LIKE 'sfin1:%'",
                                String.class))
                .isEqualTo(typed + " " + day(1));
        forgetQuota();
        ok(syncNow(synced.home().owner(), synced.connection()));
        assertThat(rows(synced.account())).isEqualTo(1);
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void newOneKeepsBothAndSkipDropsTheBanksAndNeitherAsksAgain() {
        Synced synced = synced();
        createTransaction(synced.home().owner(), synced.account(), day(2), "-12.00", null);

        answer(synced.home().owner(), onlyQuestion(synced.home().owner()), "NEW");
        createTransaction(synced.home().owner(), synced.account(), day(1), "-12.00", null);

        assertThat(count("bank_pending_matches")).isZero();
        assertThat(rows(synced.account())).isEqualTo(3);

        bank("b1", "Everyday").row("t2", daysAgo(1), "-7.00", "Cafe");
        forgetQuota();
        ok(syncNow(synced.home().owner(), synced.connection()));
        createTransaction(synced.home().owner(), synced.account(), day(1), "-7.00", null);
        answer(synced.home().owner(), onlyQuestion(synced.home().owner()), "SKIP");
        forgetQuota();
        ok(syncNow(synced.home().owner(), synced.connection()));

        assertThat(rows(synced.account())).isEqualTo(4);
        assertThat(balance(synced.home().owner(), synced.account())).isEqualByComparingTo("57.00");
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void asksWhenTheCheckInMarksABillPaidAtFinish() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Power");
        connectAndLink(home.owner(), "b1", account);
        UUID bill = bill(home);
        String week = ok(home.owner().get("/api/check-ins/current")).stringField("week");
        ok(home.owner().put("/api/check-ins/" + week, "{}"));
        String key = null;
        for (JsonNode step :
                JSON.readTree(ok(home.owner().get("/api/check-ins/" + week)).body()).get("steps")) {
            for (JsonNode item : step.get("items")) {
                if (item.toString().contains(bill.toString()) && item.has("itemKey")) {
                    key = item.get("itemKey").asString();
                }
            }
        }
        ok(
                home.owner()
                        .put(
                                "/api/check-ins/" + week + "/answers/" + key,
                                "{\"choice\":\"MARK_PAID\",\"paidFromAccountId\":\""
                                        + account
                                        + "\"}"));
        assertThat(count("bank_pending_matches")).as("a draft answer records nothing").isZero();
        JsonNode draft = JSON.readTree(ok(home.owner().get("/api/check-ins/" + week)).body());
        ok(
                home.owner()
                        .post(
                                "/api/check-ins/" + week + "/complete",
                                "{\"version\":"
                                        + draft.get("version").asLong()
                                        + ",\"basis\":\""
                                        + draft.get("basis").asString()
                                        + "\"}"));

        assertThat(rows(account)).isEqualTo(2);
        assertThat(count("bank_pending_matches")).isEqualTo(1);
    }

    @Test
    void asksNothingWhenTheBanksRowWasUsed() {
        Synced synced = synced();
        UUID bill = bill(synced.home());
        String token =
                ok(synced.home()
                                .owner()
                                .post(
                                        "/api/bank-candidates",
                                        "{\"legs\":[{\"accountId\":\""
                                                + synced.account()
                                                + "\",\"amount\":\"-12.00\",\"date\":\""
                                                + day(1)
                                                + "\"}]}"))
                        .stringField("token");

        ok(
                synced.home()
                        .owner()
                        .put(
                                "/api/bills/" + bill + "/occurrences/" + day(1),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\""
                                        + synced.account()
                                        + "\",\"actualAmount\":\"12.00\",\"bankMatchToken\":\""
                                        + token
                                        + "\"}"));

        assertThat(rows(synced.account())).isEqualTo(1);
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void asksNothingWhereNoSyncedRowMatches() {
        Synced synced = synced();
        UUID other = createAccount(synced.home().owner(), "Cash", null);

        createTransaction(synced.home().owner(), other, day(1), "-12.00", null);
        createTransaction(synced.home().owner(), synced.account(), day(1), "-13.00", null);
        createTransaction(synced.home().owner(), synced.account(), day(9), "-12.00", null);
        createTransaction(synced.home().owner(), synced.account(), day(1), "12.00", null);

        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void leavesNoQuestionOnceEitherRowIsGone() {
        Synced synced = synced();
        UUID typed =
                createTransaction(synced.home().owner(), synced.account(), day(1), "-12.00", null);

        assertThat(synced.home().owner().delete("/api/transactions/" + typed).status())
                .isEqualTo(204);

        assertThat(count("bank_pending_matches")).isZero();
        assertThat(rows(synced.account())).isEqualTo(1);
    }

    @Test
    void willNotRemoveABankRowThatHasSinceBeenUsed() {
        Synced synced = synced();
        createTransaction(synced.home().owner(), synced.account(), day(1), "-12.00", null);
        jdbc.update("UPDATE transactions SET status = 'RECONCILED' WHERE id = ?", synced.bankRow());

        JsonNode question = onlyQuestion(synced.home().owner());

        assertThat(question.get("match").isNull()).isTrue();
        ApiResponse skipped = post(synced.home().owner(), question, "SKIP");
        assertThat(skipped.status()).isEqualTo(400);
        answer(synced.home().owner(), question, "NEW");
        assertThat(rows(synced.account())).isEqualTo(2);
    }

    /** A monthly bill due yesterday. */
    private UUID bill(Household home) {
        int dayOfMonth = LocalDate.parse(day(1)).getDayOfMonth();
        return UUID.fromString(
                ok(home.owner()
                                .post(
                                        "/api/bills",
                                        "{\"name\":\"Power\",\"expectedAmount\":\"12.00\","
                                                + "\"schedule\":{\"kind\":\"MONTHLY\","
                                                + "\"dayOfMonth\":"
                                                + dayOfMonth
                                                + "}}"))
                        .stringField("id"));
    }

    private JsonNode onlyQuestion(ApiClient client) {
        JsonNode content = JSON.readTree(ok(client.get("/api/bank-matches")).body()).get("content");
        assertThat(content.size()).isEqualTo(1);
        return content.get(0);
    }

    private ApiResponse post(ApiClient client, JsonNode question, String answer) {
        return client.post(
                "/api/bank-matches/" + question.get("id").asString() + "/answer",
                "{\"answer\":\""
                        + answer
                        + "\",\"matchToken\":\""
                        + question.get("matchToken").asString()
                        + "\"}");
    }

    private void answer(ApiClient client, JsonNode question, String answer) {
        ok(post(client, question, answer));
    }
}
