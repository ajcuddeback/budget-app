package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * #184: what the bank has that the ledger has not. Pending rows are shown and never ledgered (rule
 * 18d), rows a sync writes are marked New (33d), rows left out by sync-from are counted (33e), and
 * a bank that has gone quiet says so (33f). Every test that syncs asserts the account balance.
 */
class BankPendingIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private PlatformTransactionManager transactionManager;

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(ok(response).body());
    }

    private static JsonNode bankOf(ApiClient client, UUID account) {
        return json(client.get("/api/accounts/" + account)).path("bank");
    }

    private static JsonNode pendingOf(ApiClient client, UUID account) {
        return json(client.get("/api/bank-pending?accountId=" + account));
    }

    private static List<String> payees(JsonNode entries) {
        List<String> names = new ArrayList<>();
        entries.forEach(entry -> names.add(entry.path("payeeName").asString()));
        return names;
    }

    private void syncAgain(ApiClient client, UUID connection) {
        forgetQuota();
        ok(syncNow(client, connection));
    }

    // ------------------------------------------------------------------ pending, rule 18d

    @Test
    void pendingRowsAreFetchedAndShownAndNeverMoveTheBalance() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.row("t1", daysAgo(3), "-10.00", "Posted shop")
                .pending("p1", daysAgo(1), "-23.31", "Walmart.com")
                .pending("p2", daysAgo(0), "-91.87", "Walmart.com");
        // The bank's figure counts its pending charges.
        card.balance = "-25.18";

        connectAndLink(home.owner(), "b1", account);

        assertThat(FAKE.requests.getLast().uri()).contains("&pending=1");
        assertThat(rows(account)).as("only the posted row is ledgered").isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("90.00");
        JsonNode bank = bankOf(home.owner(), account);
        assertThat(bank.path("pendingCount").asInt()).isEqualTo(2);
        assertThat(new BigDecimal(bank.path("pendingTotal").asString()))
                .isEqualByComparingTo("-115.18");
        JsonNode pending = pendingOf(home.owner(), account);
        assertThat(pending.path("count").asInt()).isEqualTo(2);
        assertThat(pending.path("currency").asString()).isEqualTo("GBP");
        assertThat(new BigDecimal(pending.path("total").asString()))
                .isEqualByComparingTo("-115.18");
        assertThat(pending.path("entries").get(0).path("date").asString()).isEqualTo(day(0));
        assertThat(payees(pending.path("entries"))).containsExactly("Walmart.com", "Walmart.com");
        // Nothing that adds money up reads pending rows: the ledger total is the posted row only.
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM transactions", BigDecimal.class))
                .isEqualByComparingTo("-10.00");
    }

    @Test
    void eachSyncReplacesTheSetWholesale() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(2), "-5.00", "First").pending("p2", daysAgo(1), "-6.00", "Kept");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isEqualTo(2);

        card.rows.clear();
        card.pending("p2", daysAgo(1), "-6.00", "Kept").pending("p3", daysAgo(0), "-7.00", "Third");
        syncAgain(home.owner(), connection);

        assertThat(payees(pendingOf(home.owner(), account).path("entries")))
                .containsExactly("Third", "Kept");
        assertThat(rows(account)).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void aPendingRowThatPostsBecomesExactlyOneLedgerRow() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        // One bank keeps the id when a charge posts; another gives the posted row a new one.
        card.pending("same", daysAgo(2), "-23.31", "Walmart.com")
                .pending("old-id", daysAgo(2), "-91.87", "Walmart.com");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");

        card.rows.clear();
        card.row("same", daysAgo(1), "-23.31", "Walmart.com")
                .row("new-id", daysAgo(1), "-91.87", "Walmart.com");
        syncAgain(home.owner(), connection);
        // And the next sync, with the bank still sending both, writes nothing again.
        syncAgain(home.owner(), connection);

        assertThat(rows(account)).isEqualTo(2);
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isZero();
        assertThat(bankOf(home.owner(), account).path("pendingCount").asInt()).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("-15.18");
    }

    @Test
    void aPendingRowAlreadyProcessedIsNeverPendingAgain() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.row("t1", daysAgo(2), "-8.00", "Shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);

        // A bank that sends a posted row back as pending must not show it twice.
        card.rows.clear();
        card.pending("t1", daysAgo(2), "-8.00", "Shop");
        syncAgain(home.owner(), connection);

        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("92.00");
    }

    @Test
    void anotherCurrencyClearsThePendingSet() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(1), "-5.00", "Shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isEqualTo(1);

        card.currency = "USD";
        syncAgain(home.owner(), connection);

        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void anAccountTheBankLeavesOutClearsThePendingSet() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        bank("b1", "Citi").pending("p1", daysAgo(1), "-5.00", "Shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isEqualTo(1);

        banks.remove("b1");
        syncAgain(home.owner(), connection);

        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"flag\":\"MISSING\"");
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isZero();
        assertThat(bankOf(home.owner(), account).path("pendingCount").asInt()).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void anAnswerOverTheRowCapClearsThePendingSet() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(1), "-5.00", "Shop");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isEqualTo(1);

        for (int index = 0; index <= SimpleFinParser.MAXIMUM_ROWS; index++) {
            card.row("t" + index, daysAgo(1), "-1.00", "Many");
        }
        syncAgain(home.owner(), connection);

        assertThat(ok(home.owner().get("/api/bank-connections")).body())
                .contains("\"flag\":\"TOO_MANY_ROWS\"");
        assertThat(pendingOf(home.owner(), account).path("count").asInt()).isZero();
        assertThat(rows(account)).isZero();
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    @Test
    void unlinkAndDisconnectDeleteThePendingSet() {
        Household home = seedHousehold();
        UUID card = createAccount(home.owner(), "Card", null);
        UUID checking = createAccount(home.owner(), "Checking", null);
        bank("b1", "Citi").pending("p1", daysAgo(1), "-5.00", "Shop");
        bank("b2", "Everyday").pending("p2", daysAgo(1), "-6.00", "Shop");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        link("b1", card, day(30)),
                        link("b2", checking, day(30))));
        assertThat(count("bank_pending_rows")).isEqualTo(2);

        assertThat(home.owner().delete("/api/bank-account-links/" + linkOf(card)).status())
                .isEqualTo(204);
        assertThat(count("bank_pending_rows")).isEqualTo(1);

        assertThat(home.owner().delete("/api/bank-connections/" + connection).status())
                .isEqualTo(204);
        assertThat(count("bank_pending_rows")).isZero();
        assertThat(accountBalance(home.owner(), card)).isEqualByComparingTo("100.00");
        assertThat(accountBalance(home.owner(), checking)).isEqualByComparingTo("100.00");
    }

    @Test
    void aPendingValueThatIsNotABooleanIsListedAndNoLongerRollsTheSyncBack() {
        // V97: the parser listed it as BAD_PENDING since V68, and the old check refused the
        // insert, so one such row lost every other row of the sync.
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday")
                .row("t1", daysAgo(2), "-10.00", "Shop")
                .raw(
                        "{\"id\":\"odd\",\"posted\":%d,\"amount\":\"-1.00\",\"pending\":\"yes\"}"
                                .formatted(daysAgo(1).getEpochSecond()));

        connectAndLink(home.owner(), "b1", account);

        assertThat(rows(account)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("90.00");
        ApiResponse listed = ok(home.owner().get("/api/bank-connections"));
        assertThat(listed.numberField("unreadableRows")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT reason FROM bank_rejected_rows", String.class))
                .isEqualTo("BAD_PENDING");
    }

    // ---------------------------------------------------------- why they differ, rule 32b

    @Test
    void whyTheyDifferCountsPendingAtTheBank() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.row("t1", daysAgo(3), "-10.00", "Posted shop")
                .pending("p1", daysAgo(1), "-23.31", "Walmart.com")
                .pending("p2", daysAgo(0), "-91.87", "Walmart.com");
        card.balance = "-25.18";
        connectAndLink(home.owner(), "b1", account);

        JsonNode gap = json(home.viewer().get("/api/accounts/" + account + "/bank-gap"));

        assertThat(new BigDecimal(gap.path("difference").asString()))
                .isEqualByComparingTo("-115.18");
        // Unchanged meaning for a client a release behind: recorded rows only.
        assertThat(new BigDecimal(gap.path("unexplained").asString()))
                .isEqualByComparingTo("-115.18");
        JsonNode atBank = gap.path("pendingAtBank");
        assertThat(atBank.path("count").asInt()).isEqualTo(2);
        assertThat(new BigDecimal(atBank.path("total").asString())).isEqualByComparingTo("-115.18");
        assertThat(atBank.path("entries")).hasSize(2);
        assertThat(atBank.path("entries").get(0).path("date").asString()).isEqualTo(day(0));
        assertThat(new BigDecimal(gap.path("unexplainedAfterPending").asString()))
                .isEqualByComparingTo("0");
    }

    @Test
    void whyTheyDifferSaysWhatPendingLeavesUnexplained() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(1), "-20.00", "Shop");
        // 100 opening, 20 pending, and 5 nobody can account for.
        card.balance = "75.00";
        connectAndLink(home.owner(), "b1", account);

        JsonNode gap = json(home.owner().get("/api/accounts/" + account + "/bank-gap"));

        assertThat(new BigDecimal(gap.path("unexplainedAfterPending").asString()))
                .isEqualByComparingTo("-5.00");
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
    }

    // ------------------------------------------------------------------- new rows, 33d

    @Test
    void aLateRowDatedBehindTheWatermarkIsWrittenAndMarkedNew() {
        // The owner's Walmart.com charges: dated Dec 24, sent by the bank on Dec 27.
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.row("t1", daysAgo(1), "-4.00", "Coffee");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        JsonNode ledger = json(home.owner().get("/api/transactions?accountId=" + account));
        Instant newest = Instant.parse(ledger.path("content").get(0).path("createdAt").asString());
        ok(home.owner().put("/api/bank-rows/seen", "{\"through\":\"" + newest + "\"}"));
        assertThat(bankOf(home.owner(), account).has("newRows")).isFalse();
        Instant watermark =
                jdbc.queryForObject(
                                "SELECT watermark FROM bank_account_links",
                                java.sql.Timestamp.class)
                        .toInstant();

        card.row("late1", daysAgo(3), "-23.31", "Walmart.com")
                .row("late2", daysAgo(3), "-91.87", "Walmart.com");
        syncAgain(home.owner(), connection);

        assertThat(daysAgo(3)).isBefore(watermark);
        assertThat(rows(account)).isEqualTo(3);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("-19.18");
        JsonNode fresh = bankOf(home.owner(), account).path("newRows");
        assertThat(fresh.path("count").asInt()).isEqualTo(2);
        assertThat(fresh.path("earliest").asString()).isEqualTo(day(3));
        assertThat(fresh.path("latest").asString()).isEqualTo(day(3));
        assertThat(fresh.path("buried").asBoolean()).as("filed below Coffee").isTrue();
        JsonNode onlyNew =
                json(home.owner().get("/api/transactions?newFromBank=true&accountId=" + account));
        assertThat(onlyNew.path("totalElements").asInt()).isEqualTo(2);
        assertThat(onlyNew.path("content").valueStream().map(row -> row.path("newFromBank")))
                .allMatch(JsonNode::asBoolean);
    }

    @Test
    void lookingMovesOnlyYourOwnMarkForwardAndNeverPastNow() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        Bank everyday = bank("b1", "Everyday");
        everyday.row("t1", daysAgo(1), "-4.00", "Coffee");
        UUID connection = connectAndLink(home.owner(), "b1", account);
        assertThat(bankOf(home.owner(), account).path("newRows").path("count").asInt())
                .isEqualTo(1);

        // A viewer may look: it is their own place in the list, never the household's data.
        ApiResponse looked =
                home.viewer().put("/api/bank-rows/seen", "{\"through\":\"9000-01-01T00:00:00Z\"}");
        assertThat(looked.status()).isEqualTo(204);

        assertThat(bankOf(home.viewer(), account).has("newRows")).isFalse();
        assertThat(bankOf(home.owner(), account).path("newRows").path("count").asInt())
                .as("the owner has not looked")
                .isEqualTo(1);
        // Capped at the server's now: a row written after is New to the viewer again.
        everyday.row("t2", daysAgo(0), "-2.00", "Tea");
        syncAgain(home.owner(), connection);
        assertThat(bankOf(home.viewer(), account).path("newRows").path("count").asInt())
                .isEqualTo(1);
        // And never backwards.
        ok(home.viewer().put("/api/bank-rows/seen", "{\"through\":\"2000-01-01T00:00:00Z\"}"));
        assertThat(bankOf(home.viewer(), account).path("newRows").path("count").asInt())
                .isEqualTo(1);
        assertThat(home.viewer().put("/api/bank-rows/seen", "{}").status()).isEqualTo(400);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1969-12-31T23:59:59Z",
                "+10000-01-01T00:00:00Z",
                "-1000000000-01-01T00:00:00Z",
                "+1000000000-12-31T23:59:59Z"
            })
    void aSeenMarkBefore1970OrAfter9999IsRefusedNamingTheField(String through) {
        Household home = seedHousehold();

        ApiResponse refused =
                home.owner().put("/api/bank-rows/seen", "{\"through\":\"" + through + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(refused.body()).contains("\"field\":\"throughInRange\"");
        assertThat(marksSet()).isZero();
    }

    @Test
    void aSeenMarkOnTheFirstDayOf1970OrTheLastOf9999IsTaken() {
        Household home = seedHousehold();

        assertThat(
                        home.owner()
                                .put(
                                        "/api/bank-rows/seen",
                                        "{\"through\":\"1970-01-01T00:00:00Z\"}")
                                .status())
                .isEqualTo(204);
        assertThat(
                        home.owner()
                                .put(
                                        "/api/bank-rows/seen",
                                        "{\"through\":\"9999-12-31T23:59:59.999999999Z\"}")
                                .status())
                .isEqualTo(204);
        assertThat(marksSet()).isEqualTo(1);
    }

    @Test
    void markingSeenWithoutACsrfTokenIsRefusedOnTheCookieTransport() {
        Household home = seedHousehold();

        ApiResponse refused =
                home.owner()
                        .withoutCsrfToken()
                        .put("/api/bank-rows/seen", "{\"through\":\"2026-01-01T00:00:00Z\"}");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(marksSet()).isZero();
    }

    @Test
    void markingSeenWorksOverABearerTokenWithNoCsrfToken() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone").withoutCsrfToken();

        ApiResponse marked =
                phone.put("/api/bank-rows/seen", "{\"through\":\"9000-01-01T00:00:00Z\"}");

        assertThat(marked.status()).isEqualTo(204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT m.bank_rows_seen_at IS NOT NULL FROM household_members m"
                                        + " JOIN users u ON u.id = m.user_id WHERE u.email = ?",
                                Boolean.class,
                                OWNER_EMAIL))
                .as("the phone's owner's own mark")
                .isTrue();
        assertThat(marksSet()).isEqualTo(1);
    }

    private long marksSet() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM household_members WHERE bank_rows_seen_at IS NOT NULL",
                Long.class);
    }

    @Test
    void aRowAdoptedBySameOneIsNeverNew() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        ok(
                home.owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"%s","amount":"-12.00","payeeName":"Cafe"}
                                """
                                        .formatted(account, day(2))));
        bank("b1", "Everyday").row("t1", daysAgo(1), "-12.00", "Cafe");
        connectAndLink(home.owner(), "b1", account);
        JsonNode question = json(home.owner().get("/api/bank-matches")).path("content").get(0);
        ok(
                home.owner()
                        .post(
                                "/api/bank-matches/" + question.path("id").asString() + "/answer",
                                "{\"answer\":\"SAME\",\"matchToken\":\""
                                        + question.path("matchToken").asString()
                                        + "\"}"));

        assertThat(rows(account)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("88.00");
        assertThat(bankOf(home.owner(), account).has("newRows")).isFalse();
    }

    // ---------------------------------------------------------------- left out, 33e

    @Test
    void rowsBeforeSyncFromAreCountedAndComeInWhenItMovesEarlier() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Checking", null);
        bank("b1", "Everyday")
                .row("old1", daysAgo(10), "-1.00", "Before")
                .row("old2", daysAgo(8), "-2.00", "Before")
                .row("in", daysAgo(2), "-3.00", "After");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, link("b1", account, day(5))));

        assertThat(rows(account)).isEqualTo(1);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("97.00");
        JsonNode bank = bankOf(home.owner(), account);
        assertThat(bank.path("leftOutRows").asInt()).isEqualTo(2);
        assertThat(bank.path("syncFrom").asString()).isEqualTo(day(5));
        assertThat(ok(home.owner().get("/api/bank-connections")).numberField("leftOutRows"))
                .isEqualTo(2);

        ok(
                home.owner()
                        .patch(
                                "/api/bank-account-links/" + linkOf(account),
                                "{\"syncFrom\":\"" + day(12) + "\"}"));
        assertThat(bankOf(home.owner(), account).path("leftOutRows").asInt()).isZero();
        syncAgain(home.owner(), connection);

        assertThat(rows(account)).isEqualTo(3);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("94.00");
        assertThat(bankOf(home.owner(), account).path("leftOutRows").asInt()).isZero();
    }

    // ------------------------------------------------------------------- quiet, 33f

    @Test
    void aBankWhoseFigureHasNotMovedForADayAndAHalfIsQuietNotFailing() {
        Household home = seedHousehold();
        UUID quiet = createAccount(home.owner(), "Northbank checking", null);
        UUID fresh = createAccount(home.owner(), "Savings", null);
        bank("b1", "Northbank").balanceAt = Instant.now().minus(3, ChronoUnit.DAYS);
        bank("b2", "Savings").balanceAt = Instant.now().minus(2, ChronoUnit.HOURS);
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(save(home.owner(), connection, link("b1", quiet, day(30)), link("b2", fresh, day(30))));

        JsonNode quietBank = bankOf(home.viewer(), quiet);
        assertThat(quietBank.path("checkFailing").asBoolean()).isFalse();
        assertThat(quietBank.path("bankName").asString()).isEqualTo("Fake Bank");
        assertThat(Instant.parse(quietBank.path("quietSince").asString()))
                .isEqualTo(banks.get("b1").balanceAt.truncatedTo(ChronoUnit.SECONDS));
        assertThat(bankOf(home.viewer(), fresh).has("quietSince")).isFalse();
        ApiResponse listed = ok(home.viewer().get("/api/bank-connections"));
        // Not a failure: the connection is OK, and the schedule keeps running.
        assertThat(listed.stringField("status")).isEqualTo("OK");
        assertThat(listed.body()).contains("\"quietSince\":\"");
        assertThat(accountBalance(home.owner(), quiet)).isEqualByComparingTo("100.00");
    }

    // ------------------------------------------------------------- isolation and roles

    @Test
    void anotherHouseholdsPendingAndNewRowsAreNotFound() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(1), "-5.00", "Shop").row("t1", daysAgo(2), "-1.00", "Shop");
        card.balance = "94.00";
        connectAndLink(home.owner(), "b1", account);
        Theirs theirs = seedTheirPendingAndNewRow();

        assertThat(home.owner().get("/api/bank-pending?accountId=" + theirs.account()).status())
                .isEqualTo(404);
        assertThat(home.viewer().get("/api/bank-pending?accountId=" + theirs.account()).status())
                .isEqualTo(404);
        JsonNode ours = json(home.owner().get("/api/bank-pending"));
        assertThat(ours.path("count").asInt()).as("only our own pending row").isEqualTo(1);
        assertThat(payees(ours.path("entries"))).containsExactly("Shop");
        assertThat(home.owner().get("/api/accounts/" + theirs.account() + "/bank-gap").status())
                .isEqualTo(404);
        JsonNode onlyNew = json(home.owner().get("/api/transactions?newFromBank=true"));
        assertThat(onlyNew.path("totalElements").asInt()).as("our one synced row").isEqualTo(1);
        assertThat(onlyNew.toString()).doesNotContain(theirs.row().toString());
        ok(home.owner().put("/api/bank-rows/seen", "{\"through\":\"9000-01-01T00:00:00Z\"}"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT bank_rows_seen_at IS NULL FROM household_members"
                                        + " WHERE household_id = ?",
                                Boolean.class,
                                theirs.household()))
                .as("their member's mark is theirs")
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_pending_rows WHERE household_id = ?",
                                Long.class,
                                theirs.household()))
                .isEqualTo(1);
    }

    @Test
    void anotherHouseholdsPendingIsNotFoundOverABearerToken() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        bank("b1", "Citi").pending("p1", daysAgo(1), "-5.00", "Shop");
        connectAndLink(home.owner(), "b1", account);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        Theirs theirs = seedTheirPendingAndNewRow();

        ApiResponse overBearer = phone.get("/api/bank-pending?accountId=" + theirs.account());
        ApiResponse overSession =
                home.owner().get("/api/bank-pending?accountId=" + theirs.account());

        assertThat(overBearer.status()).isEqualTo(404);
        assertThat(overBearer.bodyWithoutCorrelationId())
                .isEqualTo(overSession.bodyWithoutCorrelationId());
        assertThat(pendingOf(phone, account).path("count").asInt())
                .as("our own pending row, over the same token")
                .isEqualTo(1);
        assertThat(json(phone.get("/api/bank-pending")).toString()).doesNotContain("Their shop");
    }

    private record Theirs(UUID household, UUID account, UUID row) {}

    /**
     * A second household with a linked account, a pending row and a synced row, in plain SQL: the
     * API is what is under test (the AccountCrossHouseholdIT pattern).
     */
    private Theirs seedTheirPendingAndNewRow() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        UUID link = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Theirs', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role, joined_at) VALUES (?, ?, ?, 'OWNER',"
                                            + " now() - interval '30 days')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their card',"
                                            + " 'CREDIT_CARD', 'GBP', 0)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO bank_connections (id, household_id, provider,"
                                            + " secret, nonce, key_id, status, confirmed_marker,"
                                            + " created_by) SELECT ?, ?, provider, secret, nonce,"
                                            + " key_id, 'OK', gen_random_uuid(), ?"
                                            + " FROM bank_connections LIMIT 1",
                                    connection,
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO bank_account_links (id, household_id,"
                                            + " connection_id, account_id, provider_account_hash,"
                                            + " bank_name, account_name, sync_from) VALUES"
                                            + " (?, ?, ?, ?, repeat('c', 64), 'Bank', 'Card',"
                                            + " CURRENT_DATE - 30)",
                                    link,
                                    household,
                                    connection,
                                    account);
                            jdbc.update(
                                    "INSERT INTO bank_pending_rows (id, household_id, link_id,"
                                            + " provider_txn_hash, date, amount, payee) VALUES"
                                            + " (gen_random_uuid(), ?, ?, repeat('d', 64),"
                                            + " CURRENT_DATE, -9, 'Their shop')",
                                    household,
                                    link);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount, external_id) VALUES"
                                            + " (?, ?, ?, CURRENT_DATE, -9, ?)",
                                    row,
                                    household,
                                    account,
                                    "sfin1:" + "e".repeat(64));
                            jdbc.update(
                                    "INSERT INTO bank_seen_transactions (household_id,"
                                            + " provider_account_hash, provider_txn_hash,"
                                            + " transaction_id, written) VALUES"
                                            + " (?, repeat('c', 64), repeat('e', 64), ?, true)",
                                    household,
                                    row);
                        });
        return new Theirs(household, account, row);
    }

    @Test
    void aViewerReadsItAllAndNeverWrites() {
        Household home = seedHousehold();
        UUID account = createAccount(home.owner(), "Card", null);
        Bank card = bank("b1", "Citi");
        card.pending("p1", daysAgo(1), "-5.00", "Shop");
        card.balance = "95.00";
        UUID connection = connectAndLink(home.owner(), "b1", account);

        assertThat(pendingOf(home.viewer(), account).path("count").asInt()).isEqualTo(1);
        assertThat(bankOf(home.viewer(), account).path("pendingCount").asInt()).isEqualTo(1);
        assertThat(home.viewer().get("/api/accounts/" + account + "/bank-gap").status())
                .isEqualTo(200);
        forgetQuota();
        assertThat(syncNow(home.viewer(), connection).status()).isEqualTo(403);
        assertThat(
                        home.viewer()
                                .post(
                                        "/api/accounts/" + account + "/balance-corrections",
                                        "{\"statedBalance\":\"95.00\"}")
                                .status())
                .isEqualTo(403);
        assertThat(accountBalance(home.owner(), account)).isEqualByComparingTo("100.00");
        assertThat(count("bank_pending_rows")).isEqualTo(1);
    }
}
