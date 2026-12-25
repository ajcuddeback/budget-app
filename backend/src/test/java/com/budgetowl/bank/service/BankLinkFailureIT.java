package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiResponse;
import com.sun.net.httpserver.HttpHandler;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Link accounts, Sync now and a claim say why SimpleFIN failed, each with its own code, and the
 * connection keeps the reason for the Banks page (rule 33a).
 */
class BankLinkFailureIT extends BankTestBase {

    private ApiResponse askForAccounts(com.budgetowl.api.ApiClient client, UUID connection) {
        return client.post("/api/bank-connections/" + connection + "/provider-accounts", "{}");
    }

    private String lastError() {
        return jdbc.queryForObject("SELECT last_error FROM bank_connections", String.class);
    }

    private String state() {
        return jdbc.queryForObject("SELECT status FROM bank_connections", String.class);
    }

    /** Claims stay as they were; account requests get {@code handler}. */
    private void accountsAnswer(HttpHandler handler) {
        FAKE.answer(
                exchange -> {
                    if ("POST".equals(exchange.getRequestMethod())) {
                        FakeSimpleFin.respond(exchange, 200, ACCESS_URL);
                        return;
                    }
                    handler.handle(exchange);
                });
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "401, provider-refused, NEEDS_RECONNECT, NEEDS_RECONNECT (status 401), REFUSED",
        "403, provider-refused, NEEDS_RECONNECT, NEEDS_RECONNECT (status 403), REFUSED",
        "402, provider-payment-required, OK, PROVIDER_DOWN (status 402), PAYMENT_REQUIRED",
        "500, provider-error, OK, PROVIDER_DOWN (status 500), PROVIDER_ERROR",
        "503, provider-error, OK, PROVIDER_DOWN (status 503), PROVIDER_ERROR",
        "404, provider-error, OK, PROVIDER_DOWN (status 404), PROVIDER_ERROR",
        "302, provider-redirected, OK, PROVIDER_DOWN (status 302), REDIRECTED",
    })
    void saysWhySimpleFinRefusedTheAccountList(
            int status, String code, String stateAfter, String reason, String shown) {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsStatus = status;

        ApiResponse failed = askForAccounts(home.owner(), connection);

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo(code);
        assertThat(failed.body()).doesNotContain("SENTINEL", "Fake Bank");
        assertThat(lastError()).isEqualTo(reason);
        assertThat(state()).as("an unreachable bank leaves the state alone").isEqualTo(stateAfter);
        ApiResponse listed = ok(home.viewer().get("/api/bank-connections"));
        assertThat(listed.body())
                .contains("\"lastFailure\":{\"reason\":\"" + shown + "\",\"httpStatus\":" + status);
    }

    @Test
    void saysWhenSimpleFinsAnswerCannotBeRead() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsAnswer(exchange -> FakeSimpleFin.respond(exchange, 200, "{\"accounts\":"));

        ApiResponse failed = askForAccounts(home.owner(), connection);

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("provider-unreadable");
        assertThat(lastError()).isEqualTo("PROVIDER_DOWN (unreadable)");
        assertThat(state()).isEqualTo("OK");
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"lastFailure\":{\"reason\":\"UNREADABLE\",\"httpStatus\":null}");
    }

    @Test
    void saysUnreachableOnlyWhenNothingCameBack() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        // The bridge hangs up without a word.
        accountsAnswer(exchange -> exchange.close());

        ApiResponse failed = askForAccounts(home.owner(), connection);

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("provider-unavailable");
        assertThat(lastError()).startsWith("PROVIDER_DOWN (");
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"lastFailure\":{\"reason\":\"UNREACHABLE\"");
    }

    @Test
    void forgetsAnUnreachableReasonOnceTheListComesBack() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsStatus = 503;
        assertThat(askForAccounts(home.owner(), connection).status()).isEqualTo(502);
        accountsStatus = 200;
        bank("b1", "Everyday");

        ok(askForAccounts(home.owner(), connection));

        assertThat(lastError()).isNull();
        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"lastFailure\":null");
    }

    /** The owner's case: SimpleFIN with no bank connected yet. Nothing to link, and why. */
    @Test
    void answersAnEmptyListWithSimpleFinsWordsWhenNoBankIsConnected() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsAnswer(
                exchange ->
                        FakeSimpleFin.respond(
                                exchange,
                                200,
                                "{\"errlist\":[{\"code\":\"gen.none\","
                                        + "\"msg\":\"Connect a financial institution first\"}],"
                                        + "\"accounts\":[],\"connections\":[]}"));

        ApiResponse listed = ok(askForAccounts(home.owner(), connection));

        assertThat(listed.body())
                .contains("Connect a financial institution first", "\"accounts\":[]");
        assertThat(lastError()).isNull();
        assertThat(FAKE.requests.getLast().uri()).endsWith("&version=2");
    }

    @Test
    void saysWhenSimpleFinSendsAClaimElsewhere() {
        Household home = seedHousehold();
        acknowledge(home.owner());
        claimStatus = 302;

        ApiResponse failed =
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}");

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("provider-redirected");
        assertThat(FAKE.requests).as("never followed").hasSize(1);
    }

    @Test
    void showsSimpleFinsOwnMessagesWithTheList() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        messages.add("Your bank needs you to sign in again");

        ApiResponse listed = ok(askForAccounts(home.owner(), connection));

        assertThat(listed.body()).contains("Your bank needs you to sign in again");
    }

    @Test
    void refusesMembersAndViewersBeforeAskingAFailingBank() {
        Household home = seedHousehold();
        UUID connection = connect(home.owner());
        accountsStatus = 402;
        int asked = FAKE.requests.size();

        assertThat(askForAccounts(home.member(), connection).status()).isEqualTo(403);
        assertThat(askForAccounts(home.viewer(), connection).status()).isEqualTo(403);
        assertThat(askForAccounts(home.owner(), UUID.randomUUID()).status()).isEqualTo(404);

        assertThat(FAKE.requests).hasSize(asked);
        assertThat(lastError()).isNull();
    }

    @Test
    void syncNowSaysHowTheBankFailed() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);

        accountsStatus = 503;
        forgetQuota();
        ApiResponse error = syncNow(home.member(), connection);
        assertThat(error.status()).isEqualTo(502);
        assertThat(error.stringField("code")).isEqualTo("provider-error");
        assertThat(state()).isEqualTo("PROVIDER_DOWN");

        accountsStatus = 200;
        accountsAnswer(exchange -> FakeSimpleFin.respond(exchange, 200, "not json"));
        forgetQuota();
        ApiResponse unreadable = syncNow(home.owner(), connection);
        assertThat(unreadable.status()).isEqualTo(502);
        assertThat(unreadable.stringField("code")).isEqualTo("provider-unreadable");

        accountsAnswer(exchange -> FakeSimpleFin.respond(exchange, 402, ""));
        forgetQuota();
        ApiResponse payment = syncNow(home.owner(), connection);
        assertThat(payment.status()).isEqualTo(502);
        assertThat(payment.stringField("code")).isEqualTo("provider-payment-required");
        assertThat(state()).as("a 402 leaves the state as it was").isEqualTo("PROVIDER_DOWN");
        assertThat(lastError()).isEqualTo("PROVIDER_DOWN (status 402)");
    }

    /**
     * A 402 is SimpleFIN's subscription, not the access URL: once it is paid, the same connection
     * works again with no reconnect, and the reason goes (rule 33a).
     */
    @Test
    void comesBackAfterAPaymentWithoutAReconnect() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        String okBefore = state();
        long before = rows(account);

        accountsStatus = 402;
        forgetQuota();
        ApiResponse payment = syncNow(home.owner(), connection);
        assertThat(payment.status()).isEqualTo(502);
        assertThat(payment.stringField("code")).isEqualTo("provider-payment-required");
        assertThat(state()).as("no reconnect").isEqualTo(okBefore);
        assertThat(ok(home.viewer().get("/api/bank-connections")).body())
                .contains("\"lastFailure\":{\"reason\":\"PAYMENT_REQUIRED\",\"httpStatus\":402}");

        accountsStatus = 200;
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.50", "Corner shop");
        forgetQuota();
        ApiResponse paid = ok(syncNow(home.owner(), connection));

        assertThat(paid.stringField("status")).isEqualTo("OK");
        assertThat(paid.body()).contains("\"lastFailure\":null");
        assertThat(lastError()).isNull();
        assertThat(rows(account)).as("the same access URL synced").isEqualTo(before + 1);
    }

    /** SimpleFIN answers at most 90 days per request (its developer guide; rule 17a). */
    @Test
    void asksForNoMoreThanNinetyDaysAtOnce() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);

        ok(save(home.owner(), connection, link("b1", account, day(200))));

        String asked = FAKE.requests.getLast().uri();
        java.util.regex.Matcher window =
                java.util.regex.Pattern.compile("start-date=(\\d+)&end-date=(\\d+)").matcher(asked);
        assertThat(window.find()).as(asked).isTrue();
        long days = (Long.parseLong(window.group(2)) - Long.parseLong(window.group(1))) / 86_400;
        assertThat(days).isEqualTo(90);
    }

    @Test
    void saysWhenSimpleFinFailsAClaim() {
        Household home = seedHousehold();
        acknowledge(home.owner());
        claimStatus = 503;

        ApiResponse failed =
                home.owner().post("/api/bank-connections", "{\"setupToken\":\"" + TOKEN + "\"}");

        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("provider-error");
        assertThat(count("bank_connections")).isZero();
    }
}
