package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Same one?" when the bank's amount is not the one typed (rule 22a), and the account's balance gap
 * (rule 32b). Every write asserts the account balance.
 */
class BankChangedAmountIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void asksAboutATipAndSameOneTakesTheBanksAmount() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID typed = typed(home.member(), account, day(3), "-40.00", "Olive Garden");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN 1234 MAPLETON FL");

        connectAndLink(home.owner(), "b1", account);

        // Held, not written: the balance is what was typed.
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("60.00");
        assertThat(rows(account)).isEqualTo(1);
        JsonNode question = onlyQuestion(home.viewer());
        assertThat(question.get("amount").asString()).isEqualTo("-48.0000");
        JsonNode match = question.get("match");
        assertThat(match.get("transactionId").asString()).isEqualTo(typed.toString());
        assertThat(match.get("amount").asString()).isEqualTo("-40.0000");
        assertThat(match.get("adoptsAmount").asBoolean()).isTrue();
        assertThat(match.get("sameOffered").asBoolean()).isTrue();
        assertThat(match.get("amountHeldBy").isNull()).isTrue();

        answer(home.member(), question, "SAME");

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("52.00");
        assertThat(rows(account)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text || ' ' || date::text FROM transactions"
                                        + " WHERE id = ? AND external_id LIKE 'sfin1:%'",
                                String.class, typed))
                .isEqualTo("-48.0000 " + day(1));
        assertThat(count("bank_pending_matches")).isZero();
    }

    @Test
    void aChangeOverAQuarterIsNotAskedAndIsWrittenAsNew() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        typed(home.owner(), account, day(2), "-40.00", "Olive Garden");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-52.00", "OLIVE GARDEN");

        connectAndLink(home.owner(), "b1", account);

        assertThat(count("bank_pending_matches")).isZero();
        assertThat(rows(account)).isEqualTo(2);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("8.00");
    }

    @Test
    void anotherPayeeIsNotAskedEvenForASmallChange() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        typed(home.owner(), account, day(2), "-40.00", "Olive Garden");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "SHELL OIL 57444");

        connectAndLink(home.owner(), "b1", account);

        assertThat(count("bank_pending_matches")).isZero();
        assertThat(rows(account)).isEqualTo(2);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("12.00");
    }

    @Test
    void anExactAmountWithinThreeDaysComesFirst() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID exact = typed(home.owner(), account, day(2), "-48.00", "Somewhere Else");
        typed(home.owner(), account, day(2), "-40.00", "Olive Garden");
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN");

        connectAndLink(home.owner(), "b1", account);

        JsonNode match = onlyQuestion(home.owner()).get("match");
        assertThat(match.get("transactionId").asString()).isEqualTo(exact.toString());
        assertThat(match.get("adoptsAmount").asBoolean()).isFalse();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("12.00");
    }

    @Test
    void aBillPaymentKeepsItsAmountSoOnlyNewOneAndSkipAreOffered() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID bill = bill(home, "Power", "40.00");
        ok(
                home.owner()
                        .put(
                                "/api/bills/" + bill + "/occurrences/" + day(1),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\""
                                        + account
                                        + "\",\"actualAmount\":\"40.00\",\"paidDate\":\""
                                        + day(2)
                                        + "\"}"));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "POWER");

        connectAndLink(home.owner(), "b1", account);

        JsonNode question = onlyQuestion(home.owner());
        JsonNode match = question.get("match");
        assertThat(match.get("sameOffered").asBoolean()).isFalse();
        assertThat(match.get("adoptsAmount").asBoolean()).isFalse();
        assertThat(match.get("amountHeldBy").asString()).isEqualTo("BILL");
        assertThat(post(home.owner(), question, "SAME").status()).isEqualTo(400);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("60.00");

        answer(home.owner(), question, "NEW");

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("12.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT actual_amount::text FROM bill_occurrences", String.class))
                .isEqualTo("40.0000");
    }

    @Test
    void aSplitRowKeepsItsAmountSoSameOneIsNotOffered() {
        // #96 with #166: a split row's lines must add up to it, so a bank question never changes
        // its amount (the deferred trigger would refuse the commit).
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID typed = typed(home.member(), account, day(3), "-40.00", "Olive Garden");
        long version = home.owner().get("/api/transactions/" + typed).numberField("version");
        ok(
                home.owner()
                        .patch(
                                "/api/transactions/" + typed,
                                ("{\"version\":%d,\"splits\":[{\"amount\":\"-25.00\",\"categoryId\":null},"
                                                + "{\"amount\":\"-15.00\",\"categoryId\":null}]}")
                                        .formatted(version)));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN 1234 MAPLETON FL");

        connectAndLink(home.owner(), "b1", account);

        JsonNode question = onlyQuestion(home.owner());
        JsonNode match = question.get("match");
        assertThat(match.get("sameOffered").asBoolean()).isFalse();
        assertThat(match.get("adoptsAmount").asBoolean()).isFalse();
        assertThat(match.get("amountHeldBy").asString()).isEqualTo("SPLIT");
        assertThat(post(home.owner(), question, "SAME").status()).isEqualTo(400);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("60.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .isEqualTo("-40.0000");
    }

    @Test
    void aRowADebtPaymentNamesKeepsItsAmountSoSameOneIsNotOffered() {
        // #170 with #166: "Match to a bill or debt" made the typed row a loan's payment, at its
        // amount. A bank question never changes that amount: the payment would no longer match it.
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        UUID typed = typed(home.member(), account, day(3), "-40.00", "Ally Auto");
        ApiResponse loan =
                ok(
                        home.owner()
                                .post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"5000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"40"}
                                        """
                                                .formatted(day(30))));
        ok(
                home.owner()
                        .post(
                                "/api/debts/" + loan.stringField("id") + "/payments",
                                ("{\"paidDate\":\"%s\",\"amount\":\"40.00\","
                                                + "\"transactionId\":\"%s\",\"recordTransaction\":false}")
                                        .formatted(day(3), typed)));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "ALLY AUTO PAYMENT");

        connectAndLink(home.owner(), "b1", account);

        JsonNode question = onlyQuestion(home.owner());
        JsonNode match = question.get("match");
        assertThat(match.get("sameOffered").asBoolean()).isFalse();
        assertThat(match.get("amountHeldBy").asString()).isEqualTo("DEBT");
        assertThat(post(home.owner(), question, "SAME").status()).isEqualTo(400);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .isEqualTo("-40.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text FROM debt_payments WHERE transaction_id = ?",
                                String.class,
                                typed))
                .isEqualTo("40.0000");
    }

    @Test
    void moneyMovedToAnInvestmentKeepsItsAmountSoSameOneIsNotOffered() {
        // #161 with #166: the move set the investment's value by this amount; a bank question
        // must not change it silently.
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        String currency = home.owner().get("/api/accounts/" + account).stringField("currency");
        UUID robo =
                UUID.fromString(
                        ok(home.owner()
                                        .post(
                                                "/api/assets",
                                                ("{\"name\":\"Robo\",\"kind\":\"INVESTMENT\",\"valuation\":\"MANUAL\","
                                                                + "\"currency\":\"%s\",\"value\":\"1000.00\",\"valueAsOf\":\"%s\"}")
                                                        .formatted(currency, day(30))))
                                .stringField("id"));
        UUID typed = typed(home.member(), account, day(3), "-40.00", "Olive Garden");
        ok(
                home.owner()
                        .put(
                                "/api/transactions/" + typed + "/investment-move",
                                "{\"assetId\":\"" + robo + "\"}"));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN 1234 MAPLETON FL");

        connectAndLink(home.owner(), "b1", account);

        JsonNode question = onlyQuestion(home.owner());
        JsonNode match = question.get("match");
        assertThat(match.get("sameOffered").asBoolean()).isFalse();
        assertThat(match.get("amountHeldBy").asString()).isEqualTo("INVESTMENT");
        assertThat(post(home.owner(), question, "SAME").status()).isEqualTo(400);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("60.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount::text FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .isEqualTo("-40.0000");
    }

    @Test
    void sameOneMovesTheEnvelopeEntryWithTheAmount() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        String month = LocalDate.parse(day(3)).toString().substring(0, 7);
        UUID envelope =
                UUID.fromString(
                        ok(home.owner()
                                        .post(
                                                "/api/envelopes",
                                                "{\"name\":\"Eating out\",\"period\":\""
                                                        + month
                                                        + "\",\"amount\":\"200.00\"}"))
                                .stringField("id"));
        ok(
                home.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-40.00\","
                                                .formatted(account, day(3))
                                        + "\"payeeName\":\"Olive Garden\",\"envelopeId\":\""
                                        + envelope
                                        + "\"}"));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN");
        connectAndLink(home.owner(), "b1", account);

        answer(home.owner(), onlyQuestion(home.owner()), "SAME");

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("52.00");
        assertThat(jdbc.queryForObject("SELECT amount FROM envelope_entries", BigDecimal.class))
                .isEqualByComparingTo("48.00");
    }

    @Test
    void asksTheOtherWayRoundWhenTheTipPostedFirst() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(1), "-48.00", "OLIVE GARDEN 1234");
        connectAndLink(home.owner(), "b1", account);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("52.00");

        UUID typed = typed(home.member(), account, day(2), "-40.00", "Olive Garden");

        // Nothing changes until it is answered: both count.
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("12.00");
        JsonNode question = onlyQuestion(home.owner());
        assertThat(question.get("bankRowId").isNull()).isFalse();
        assertThat(question.get("match").get("adoptsAmount").asBoolean()).isTrue();

        answer(home.member(), question, "SAME");

        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("52.00");
        assertThat(rows(account)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT id::text || ' ' || amount::text FROM transactions",
                                String.class))
                .isEqualTo(typed + " -48.0000");
    }

    @Test
    void theGapListsWhatTheBankHasNotMatchedYet() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        Bank everyday = bank("b1", "Everyday").row("t1", daysAgo(3), "-10.00", "Grocer");
        everyday.balance = "90.00";
        everyday.balanceAt = daysAgo(1);
        connectAndLink(home.owner(), "b1", account);
        UUID pending = typed(home.owner(), account, day(2), "-40.00", "Dinner Place");
        UUID later = typed(home.owner(), account, day(0), "-5.00", "Coffee");

        JsonNode bank =
                JSON.readTree(ok(home.viewer().get("/api/accounts/" + account)).body()).get("bank");
        assertThat(bank.get("balance").asString()).isEqualTo("90.0000");
        assertThat(bank.get("ledgerBalance").asString()).isEqualTo("50.0000");

        JsonNode gap = JSON.readTree(ok(home.viewer().get(gapOf(account))).body());

        assertThat(gap.get("currency").asString()).isEqualTo("GBP");
        assertThat(gap.get("bankBalance").asString()).isEqualTo("90.0000");
        assertThat(gap.get("ledgerBalance").asString()).isEqualTo("50.0000");
        assertThat(gap.get("difference").asString()).isEqualTo("40.0000");
        assertThat(gap.get("asOfDate").asString()).isEqualTo(day(1));
        JsonNode notAtBank = gap.get("notAtBank");
        assertThat(notAtBank.get("count").asLong()).isEqualTo(1);
        assertThat(notAtBank.get("total").asString()).isEqualTo("-40.0000");
        assertThat(notAtBank.get("entries").get(0).get("transactionId").asString())
                .isEqualTo(pending.toString());
        assertThat(notAtBank.get("entries").get(0).get("payeeName").asString())
                .isEqualTo("Dinner Place");
        JsonNode afterIt = gap.get("later");
        assertThat(afterIt.get("count").asLong()).isEqualTo(1);
        assertThat(afterIt.get("entries").get(0).get("transactionId").asString())
                .isEqualTo(later.toString());
        assertThat(gap.get("unexplained").asString()).isEqualTo("0.0000");
        // Reading moved nothing.
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("45.00");
    }

    @Test
    void theGapCountsWhatWasStillPendingWhenTheAccountWasLinked() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        typed(home.owner(), account, day(20), "-7.00", "Old Posted Coffee");
        UUID pending = typed(home.owner(), account, day(3), "-40.00", "Dinner Place");
        Bank everyday = bank("b1", "Everyday");
        everyday.balance = "93.00";
        everyday.balanceAt = daysAgo(1);
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        // The usual default: the day after the newest entry, so the pending one is before it.
        ok(save(home.owner(), connection, link("b1", account, day(1))));

        JsonNode notAtBank =
                JSON.readTree(ok(home.member().get(gapOf(account))).body()).get("notAtBank");

        assertThat(notAtBank.get("count").asLong()).isEqualTo(1);
        assertThat(notAtBank.get("entries").get(0).get("transactionId").asString())
                .isEqualTo(pending.toString());
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("53.00");
    }

    @Test
    void theGapIsOnlyForALinkedAccountWithABankBalance() {
        Household home = seedHousehold();
        UUID unlinked = createAccount(home.owner(), "Cash", null);

        assertThat(home.viewer().get(gapOf(unlinked)).status()).isEqualTo(404);
        assertThat(home.viewer().get(gapOf(UUID.randomUUID())).status()).isEqualTo(404);
        assertThat(anonymous().get(gapOf(unlinked)).status()).isEqualTo(401);
    }

    // ----------------------------------------------------------------------------- helpers

    private static String gapOf(UUID account) {
        return "/api/accounts/" + account + "/bank-gap";
    }

    private UUID typed(ApiClient client, UUID account, String date, String amount, String payee) {
        ApiResponse made =
                ok(
                        client.post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\",\"payeeName\":\"%s\"}"
                                        .formatted(account, date, amount, payee)));
        return UUID.fromString(made.stringField("id"));
    }

    /** A monthly bill due yesterday. */
    private UUID bill(Household home, String name, String amount) {
        int dayOfMonth = LocalDate.parse(day(1)).getDayOfMonth();
        return UUID.fromString(
                ok(home.owner()
                                .post(
                                        "/api/bills",
                                        "{\"name\":\""
                                                + name
                                                + "\",\"expectedAmount\":\""
                                                + amount
                                                + "\",\"schedule\":{\"kind\":\"MONTHLY\","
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
