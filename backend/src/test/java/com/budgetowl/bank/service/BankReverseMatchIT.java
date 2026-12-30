package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.CoversMoneyWrites;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The bank's row arrived first, and the same money was then recorded another way (rule 22a). */
@CoversMoneyWrites(
        value = {"BankMatchService#answer"},
        writers = {com.budgetowl.bank.service.BankMatchService.class})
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

        assertThat(accountBalance(synced.home().owner(), synced.account()))
                .isEqualByComparingTo("76.00");
        JsonNode question = onlyQuestion(synced.home().owner());
        assertThat(question.get("bankRowId").asString()).isEqualTo(synced.bankRow().toString());
        assertThat(question.get("match").get("transactionId").asString())
                .isEqualTo(typed.toString());

        answer(synced.home().member(), question, "SAME");

        assertThat(accountBalance(synced.home().owner(), synced.account()))
                .isEqualByComparingTo("88.00");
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
        assertThat(accountBalance(synced.home().owner(), synced.account()))
                .isEqualByComparingTo("57.00");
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

    /** Every request that takes the flag, sent with it and then without it. */
    @Test
    void asksNothingWhenTheBankRowWasDeclinedAndAsksWhenTheFlagIsAbsent() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        Bank bank = bank("b1", "Everyday");
        for (int i = 1; i <= 12; i++) {
            bank.row("t" + i, daysAgo(1), "-" + (20 + (i + 1) / 2) + ".00", "Out " + i);
        }
        bank.row("in1", daysAgo(1), "900.00", "Pay").row("in2", daysAgo(1), "900.00", "Pay");
        connectAndLink(owner, "b1", account);
        UUID card = card(owner, "Visa");
        UUID other = card(owner, "Citi");
        UUID debt = createDebt(owner, "Loan", "500.00", "1.000", "10.00", null);
        UUID goal =
                id(
                        owner.post(
                                "/api/goals",
                                "{\"name\":\"Trip\",\"targetAmount\":\"600\","
                                        + "\"startingAmount\":\"100\",\"accountId\":\""
                                        + createAccount(owner, "Savings", null)
                                        + "\"}"));
        String date = day(1);

        declinedThenAbsent(
                flag ->
                        owner.put(
                                "/api/bills/" + bill(home, "21.00") + "/occurrences/" + date,
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\""
                                        + account
                                        + "\",\"actualAmount\":\"21.00\""
                                        + flag
                                        + "}"));
        declinedThenAbsent(
                flag ->
                        owner.post(
                                "/api/debts/" + debt + "/payments",
                                "{\"paidDate\":\""
                                        + date
                                        + "\",\"amount\":\"22.00\",\"paidFromAccountId\":\""
                                        + account
                                        + "\",\"recordTransaction\":true"
                                        + flag
                                        + "}"));
        declinedThenAbsent(
                flag ->
                        owner.post(
                                "/api/accounts/" + card + "/card-payments",
                                "{\"fromAccountId\":\""
                                        + account
                                        + "\",\"amount\":\"23.00\",\"date\":\""
                                        + date
                                        + "\""
                                        + flag
                                        + "}"));
        declinedThenAbsent(
                flag ->
                        owner.post(
                                "/api/card-payments",
                                "{\"fromAccountId\":\""
                                        + account
                                        + "\",\"date\":\""
                                        + date
                                        + "\",\"cards\":[{\"accountId\":\""
                                        + other
                                        + "\",\"amount\":\"24.00\"}]"
                                        + flag
                                        + "}"));
        declinedThenAbsent(
                flag ->
                        owner.post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"25.00\",\"date\":\""
                                        + date
                                        + "\",\"fromAccountId\":\""
                                        + account
                                        + "\""
                                        + flag
                                        + "}"));
        int[] next = {0};
        declinedThenAbsent(
                flag ->
                        owner.put(
                                "/api/income/"
                                        + salary(owner, account, "Salary " + next[0]++)
                                        + "/paychecks/"
                                        + date,
                                "{\"receivedAmount\":\"900.00\",\"recordDeposit\":true"
                                        + flag
                                        + "}"));
    }

    private UUID salary(ApiClient owner, UUID account, String name) {
        return id(
                owner.post(
                        "/api/income",
                        "{\"name\":\""
                                + name
                                + "\",\"amount\":\"900.00\",\"accountId\":\""
                                + account
                                + "\",\"schedule\":{\"kind\":\"WEEKLY\",\"dayOfWeek\":\""
                                + LocalDate.parse(day(1)).getDayOfWeek()
                                + "\"}}"));
    }

    private void declinedThenAbsent(Function<String, ApiResponse> request) {
        long before = count("bank_pending_matches");
        ok(request.apply(",\"bankRowsDeclined\":true"));
        assertThat(count("bank_pending_matches")).as("declined").isEqualTo(before);
        ok(request.apply(""));
        assertThat(count("bank_pending_matches")).as("absent").isEqualTo(before + 1);
    }

    private UUID card(ApiClient owner, String name) {
        return id(
                owner.post(
                        "/api/accounts",
                        "{\"name\":\""
                                + name
                                + "\",\"type\":\"CREDIT_CARD\",\"currency\":\"GBP\","
                                + "\"openingBalance\":\"-100.00\"}"));
    }

    private static UUID id(ApiResponse created) {
        return UUID.fromString(ok(created).stringField("id"));
    }

    @Test
    void removesNoBankRowThatHasChangedSinceTheQuestionWasRaised() {
        Synced synced = synced();
        createTransaction(synced.home().owner(), synced.account(), day(2), "-12.00", null);
        JsonNode shown = onlyQuestion(synced.home().owner());

        for (String change : List.of("\"amount\":\"-120.00\"", "\"date\":\"" + day(9) + "\"")) {
            edit(synced, "\"amount\":\"-12.00\",\"date\":\"" + day(1) + "\"");
            edit(synced, change);
            BigDecimal before = accountBalance(synced.home().owner(), synced.account());
            JsonNode now = onlyQuestion(synced.home().owner());
            assertThat(now.get("match").isNull()).as(change).isTrue();
            assertThat(now.get("matchToken").asString())
                    .isNotEqualTo(shown.get("matchToken").asString());
            for (String answer : List.of("SKIP", "SAME")) {
                assertThat(post(synced.home().owner(), shown, answer).status()).isEqualTo(409);
                assertThat(post(synced.home().owner(), now, answer).status()).isEqualTo(400);
            }
            assertThat(rows(synced.account())).isEqualTo(2);
            assertThat(accountBalance(synced.home().owner(), synced.account()))
                    .isEqualByComparingTo(before);
        }

        BigDecimal before = accountBalance(synced.home().owner(), synced.account());
        answer(synced.home().owner(), onlyQuestion(synced.home().owner()), "NEW");
        assertThat(accountBalance(synced.home().owner(), synced.account()))
                .isEqualByComparingTo(before);
        assertThat(count("bank_pending_matches")).isZero();
    }

    private void edit(Synced synced, String fields) {
        String path = "/api/transactions/" + synced.bankRow();
        long version =
                JSON.readTree(ok(synced.home().owner().get(path)).body()).get("version").asLong();
        ok(synced.home().owner().patch(path, "{" + fields + ",\"version\":" + version + "}"));
    }

    @Test
    void sameOneMovesTheBillsAndTheDebtPaymentsDateWithTheRow() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(3), "-12.00", "Power");
        connectAndLink(owner, "b1", account);
        UUID bill = bill(home);
        createDebt(owner, "Loan", "500.00", "1.000", "12.00", bill);
        ok(
                owner.put(
                        "/api/bills/" + bill + "/occurrences/" + day(1),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\""
                                + account
                                + "\",\"actualAmount\":\"12.00\",\"paidDate\":\""
                                + day(1)
                                + "\",\"recordDebtPayment\":true}"));

        answer(owner, onlyQuestion(owner), "SAME");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT (SELECT paid_date::text FROM bill_occurrences) || ' ' ||"
                                        + " (SELECT paid_date::text FROM debt_payments) || ' ' ||"
                                        + " (SELECT date::text FROM transactions)",
                                String.class))
                .isEqualTo(day(3) + " " + day(3) + " " + day(3));
        assertThat(accountBalance(owner, account)).isEqualByComparingTo("88.00");
    }

    @Test
    void sameOneKeepsTheDateOfARowAnAssetSaleRecords() {
        Synced synced = synced();
        UUID typed =
                createTransaction(synced.home().owner(), synced.account(), day(2), "-12.00", null);
        jdbc.update(
                "INSERT INTO assets (id, household_id, name, kind, currency, valuation, sold_on,"
                        + " sold_amount, sold_transaction_id) SELECT gen_random_uuid(), id, 'Bike',"
                        + " 'OTHER', 'GBP', 'MANUAL', CURRENT_DATE, 12, ? FROM households",
                typed);

        JsonNode question = onlyQuestion(synced.home().owner());
        assertThat(question.get("match").get("adoptsDate").asBoolean()).isFalse();
        answer(synced.home().owner(), question, "SAME");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM transactions WHERE id = ?",
                                String.class,
                                typed))
                .isEqualTo(day(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"bill", "debt", "moved"})
    void removesNoBankRowThatHasSinceBeenAttachedToABillOrADebtOrMoved(String drift) {
        Synced synced = synced();
        createTransaction(synced.home().owner(), synced.account(), day(2), "-12.00", null);
        JsonNode shown = onlyQuestion(synced.home().owner());

        if (drift.equals("moved")) {
            UUID other = createAccount(synced.home().owner(), "Cash", null);
            // No edit moves a row between accounts, so the move is made directly.
            jdbc.update(
                    "UPDATE transactions SET account_id = ? WHERE id = ?", other, synced.bankRow());
        } else {
            UUID bill = bill(synced.home());
            if (drift.equals("debt")) {
                createDebt(synced.home().owner(), "Loan", "500.00", "1.000", "12.00", bill);
            }
            ok(
                    synced.home()
                            .owner()
                            .post(
                                    "/api/transactions/" + synced.bankRow() + "/plan-link",
                                    "{\"billId\":\""
                                            + bill
                                            + "\",\"dueDate\":\""
                                            + day(1)
                                            + "\",\"recordDebtPayment\":"
                                            + drift.equals("debt")
                                            + "}"));
        }

        long before = count("transactions");
        JsonNode now = onlyQuestion(synced.home().owner());
        assertThat(now.get("match").isNull()).as(drift).isTrue();
        for (String answer : List.of("SKIP", "SAME")) {
            assertThat(post(synced.home().owner(), shown, answer).status()).isEqualTo(409);
            assertThat(post(synced.home().owner(), now, answer).status()).isEqualTo(400);
        }
        assertThat(count("transactions")).isEqualTo(before);
        answer(synced.home().owner(), now, "NEW");
    }

    @Test
    void sameOneMovesAGoalContributionsDateWithTheRow() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Savings", null);
        bank("b1", "Everyday").row("t1", daysAgo(3), "12.00", "Set aside");
        connectAndLink(owner, "b1", account);
        UUID typed = createTransaction(owner, account, day(1), "12.00", null);
        UUID goal =
                id(
                        owner.post(
                                "/api/goals",
                                "{\"name\":\"Trip\",\"targetAmount\":\"600\",\"accountId\":\""
                                        + account
                                        + "\"}"));
        ok(
                owner.post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"12.00\",\"date\":\""
                                + day(1)
                                + "\",\"transactionId\":\""
                                + typed
                                + "\"}"));

        answer(owner, onlyQuestion(owner), "SAME");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT contributed_on::text FROM goal_contributions",
                                String.class))
                .isEqualTo(day(3));
        assertThat(accountBalance(owner, account)).isEqualByComparingTo("112.00");
    }

    @Test
    void sameOneKeepsTheDateOfARowAMetalEntryRecords() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(3), "-12.00", "Dealer");
        connectAndLink(owner, "b1", account);
        UUID coins =
                id(
                        owner.post(
                                "/api/assets",
                                "{\"name\":\"Coins\",\"kind\":\"PRECIOUS_METAL\","
                                        + "\"valuation\":\"MANUAL\",\"metal\":\"GOLD\","
                                        + "\"quantity\":\"10\",\"unit\":\"TROY_OUNCE\","
                                        + "\"purity\":\"0.9999\",\"value\":\"1000\","
                                        + "\"valueAsOf\":\""
                                        + day(1)
                                        + "\",\"currency\":\"GBP\"}"));
        ok(
                owner.post(
                        "/api/assets/" + coins + "/metal-entries",
                        "{\"kind\":\"BOUGHT\",\"date\":\""
                                + day(1)
                                + "\",\"quantity\":\"1\",\"amount\":\"12.00\","
                                + "\"fromAccountId\":\""
                                + account
                                + "\"}"));

        JsonNode question = onlyQuestion(owner);
        assertThat(question.get("match").get("adoptsDate").asBoolean()).isFalse();
        answer(owner, question, "SAME");

        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text || ' ' ||"
                                        + " (SELECT entry_date::text FROM metal_entries WHERE transaction_id IS NOT NULL)"
                                        + " FROM transactions",
                                String.class))
                .isEqualTo(day(1) + " " + day(1));
        assertThat(accountBalance(owner, account)).isEqualByComparingTo("88.00");
    }

    @Test
    void sameOneTakesNoDateThatHasNotComeYetForTheRowOrWhatItPaid() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(0), "-12.00", "Power");
        connectAndLink(owner, "b1", account);
        UUID bill = bill(home);
        createDebt(owner, "Loan", "500.00", "1.000", "12.00", bill);
        markPaid(owner, bill, account, day(0), true);
        // A sync refuses a date far ahead and lets one a few hours ahead through; set here, so the
        // test does not depend on the hour it runs at.
        jdbc.update("UPDATE bank_pending_matches SET date = date + 3");
        jdbc.update("UPDATE transactions SET date = date + 3 WHERE external_id LIKE 'sfin1:%'");

        JsonNode question = onlyQuestion(owner);
        assertThat(question.get("match").get("adoptsDate").asBoolean()).isFalse();
        answer(owner, question, "SAME");

        assertThat(dates()).isEqualTo(day(0) + " " + day(0) + " " + day(0));
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void sameOneRebooksTheInterestWhenADebtPaymentChangesMonth() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        LocalDate first = LocalDate.parse(day(0)).withDayOfMonth(1);
        LocalDate before = first.minusDays(1);
        bank("b1", "Everyday")
                .row("t1", before.atTime(12, 0).toInstant(ZoneOffset.UTC), "-12.00", "Loan co");
        UUID connection = connect(owner);
        listBankAccounts(owner, connection);
        ok(save(owner, connection, link("b1", account, day(45))));
        UUID debt = createDebt(owner, "Loan", "500.00", "12.000", "12.00", null);
        jdbc.update("UPDATE debts SET anchor_date = ?", before.minusDays(10));
        pay(owner, debt, before, "50.00", "");
        pay(
                owner,
                debt,
                first,
                "12.00",
                ",\"recordTransaction\":true,\"paidFromAccountId\":\"" + account + "\"");
        // A payment today keeps the balance a logged one on every day of the month. Without it, the
        // answer moves the last payment to the last day of last month, and from the same day this
        // month (Dec 30 for Nov 30) a whole month has passed: the balance rightly assumes this
        // month's minimum, and the exact figure below would hold only early in the month.
        pay(owner, debt, LocalDate.parse(day(0)), "7.00", "");
        String interest = "SELECT interest FROM debt_payments WHERE amount = 12";
        assertThat(jdbc.queryForObject(interest, BigDecimal.class)).isPositive();
        BigDecimal owed = owed(owner, debt);
        BigDecimal held = accountBalance(owner, account);

        answer(owner, onlyQuestion(owner), "SAME");

        assertThat(jdbc.queryForObject(interest, BigDecimal.class)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT paid_date::text FROM debt_payments WHERE amount = 12",
                                String.class))
                .isEqualTo(before.toString());
        BigDecimal principal =
                jdbc.queryForObject("SELECT sum(principal) FROM debt_payments", BigDecimal.class);
        assertThat(owed(owner, debt))
                .isEqualByComparingTo(new BigDecimal("500.00").subtract(principal))
                .isLessThan(owed);
        // The bank's row went and the recorded one stayed: the money left once.
        assertThat(accountBalance(owner, account))
                .isEqualByComparingTo(held.add(new BigDecimal("12.00")));
    }

    /** The other writer is played by a trigger that lets no update of the occurrence land. */
    @Test
    void answersAConflictWhenTheBillsOccurrenceChangedUnderTheAnswer() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID account = createAccount(owner, "Checking", null);
        bank("b1", "Everyday").row("t1", daysAgo(3), "-12.00", "Power");
        connectAndLink(owner, "b1", account);
        markPaid(owner, bill(home), account, day(1), false);
        JsonNode question = onlyQuestion(owner);
        jdbc.execute(
                "CREATE FUNCTION lose_race() RETURNS trigger LANGUAGE plpgsql AS"
                        + " 'BEGIN RETURN NULL; END'");
        try {
            jdbc.execute(
                    "CREATE TRIGGER lose_race BEFORE UPDATE ON bill_occurrences"
                            + " FOR EACH ROW EXECUTE FUNCTION lose_race()");
            ApiResponse answered = post(owner, question, "SAME");
            assertThat(answered.status()).as(answered.body()).isEqualTo(409);
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS lose_race ON bill_occurrences");
            jdbc.execute("DROP FUNCTION lose_race()");
        }
        assertThat(count("transactions")).isEqualTo(2);
        assertThat(count("bank_pending_matches")).isEqualTo(1);
    }

    private void markPaid(ApiClient owner, UUID bill, UUID account, String paidOn, boolean toDebt) {
        ok(
                owner.put(
                        "/api/bills/" + bill + "/occurrences/" + day(1),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\""
                                + account
                                + "\",\"actualAmount\":\"12.00\",\"paidDate\":\""
                                + paidOn
                                + "\",\"recordDebtPayment\":"
                                + toDebt
                                + "}"));
    }

    private String dates() {
        return jdbc.queryForObject(
                "SELECT (SELECT paid_date::text FROM bill_occurrences) || ' ' ||"
                        + " (SELECT paid_date::text FROM debt_payments) || ' ' ||"
                        + " (SELECT date::text FROM transactions)",
                String.class);
    }

    private static void pay(
            ApiClient owner, UUID debt, LocalDate date, String amount, String more) {
        ok(
                owner.post(
                        "/api/debts/" + debt + "/payments",
                        "{\"paidDate\":\""
                                + date
                                + "\",\"amount\":\""
                                + amount
                                + "\""
                                + more
                                + "}"));
    }

    private static BigDecimal owed(ApiClient owner, UUID debt) {
        return new BigDecimal(ok(owner.get("/api/debts/" + debt)).stringField("balance"));
    }

    /** A monthly bill due yesterday. */
    private UUID bill(Household home) {
        return bill(home, "12.00");
    }

    private UUID bill(Household home, String amount) {
        int dayOfMonth = LocalDate.parse(day(1)).getDayOfMonth();
        return UUID.fromString(
                ok(home.owner()
                                .post(
                                        "/api/bills",
                                        "{\"name\":\"Power "
                                                + UUID.randomUUID()
                                                + "\",\"expectedAmount\":\""
                                                + amount
                                                + "\","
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
