package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Why some synced moves between two of the household's own bank accounts paired and others did not,
 * and what 2026-12-30 does about it (ADR-0082's 2026-12-30 amendment, bank-connections.md rule
 * 28c). Over real HTTP, with the fake bank; values are invented.
 *
 * <p><b>The cause:</b> the matcher pairs a mutual, unique match between two bank accounts on its
 * own only when neither row has a category. A rule scoped to checking that files "overdraft" lines
 * (written for the bank's overdraft fees) also filed the checking side of an overdraft transfer, so
 * that pair was a question about the checking row while the savings row stayed in <em>Needs a
 * category</em> and counted as spending. A plain transfer between the same two accounts, which no
 * rule names, paired. Pair A pairs, pair B does not.
 */
class BankTransferEvidenceIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired PlatformTransactionManager transactionManager;

    private record World(Household home, UUID connection, UUID savings, UUID checking, UUID card) {}

    /**
     * Joint Savings and Joint Checking, each linked, and a rule on checking that files overdraft
     * lines; with or without the accounts' last four digits.
     */
    private World world(boolean lastFours, boolean card) {
        Household home = seedHousehold();
        UUID savings = account(home.owner(), "Joint Savings", "SAVINGS", lastFours ? "2201" : null);
        UUID checking =
                account(home.owner(), "Joint Checking", "CHECKING", lastFours ? "4412" : null);
        UUID cardAccount =
                card ? account(home.owner(), "Northbank Card", "CREDIT_CARD", null) : null;
        bank("s1", "Saver");
        bank("k1", "Everyday");
        if (card) {
            bank("c1", "Card");
        }
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        if (card) {
            ok(
                    save(
                            home.owner(),
                            connection,
                            link("s1", savings, day(30)),
                            link("k1", checking, day(30)),
                            link("c1", cardAccount, day(30))));
        } else {
            ok(
                    save(
                            home.owner(),
                            connection,
                            link("s1", savings, day(30)),
                            link("k1", checking, day(30))));
        }
        return new World(home, connection, savings, checking, cardAccount);
    }

    private UUID account(ApiClient client, String name, String type, String lastFour) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s",
                         "lastFour":%s}
                        """
                                .formatted(
                                        name,
                                        type,
                                        "CREDIT_CARD".equals(type) ? "0.00" : "1000.00",
                                        lastFour == null ? "null" : "\"" + lastFour + "\""));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    /** "Overdraft" lines in checking filed under a category: the rule written for the fees. */
    private UUID overdraftRule(World world) {
        UUID category = seededCategoryId("Groceries");
        ApiResponse rule =
                world.home()
                        .owner()
                        .post(
                                "/api/rules",
                                """
                                {"matchKind":"CONTAINS","matchText":"overdraft","accountId":"%s",
                                 "categoryId":"%s"}
                                """
                                        .formatted(world.checking(), category));
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        return category;
    }

    private void sync(World world) {
        forgetQuota();
        ok(syncNow(world.home().owner(), world.connection()));
    }

    private UUID rowIn(UUID account, String externalTail) {
        return jdbc.queryForObject(
                "SELECT id FROM transactions WHERE account_id = ? AND note LIKE ?",
                UUID.class,
                account,
                "%" + externalTail);
    }

    private UUID groupOf(UUID row) {
        return jdbc.queryForObject(
                "SELECT transfer_group_id FROM transactions WHERE id = ?", UUID.class, row);
    }

    private UUID categoryOf(UUID row) {
        return jdbc.queryForObject(
                "SELECT category_id FROM transactions WHERE id = ?", UUID.class, row);
    }

    private static JsonNode overview(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/bank-pairs")).body());
    }

    /** Home's figures for the month the rows are dated in. */
    private static JsonNode summary(ApiClient client) {
        return JSON.readTree(
                ok(client.get("/api/periods/" + day(1).substring(0, 7) + "/summary")).body());
    }

    private static BigDecimal figure(JsonNode summary, String field) {
        return new BigDecimal(summary.get(field).asString());
    }

    private static String uncategorised(ApiClient client) {
        return ok(client.get("/api/transactions?uncategorised=true&size=100")).body();
    }

    private static ApiResponse answer(ApiClient client, UUID row, String answer, UUID with) {
        return client.post(
                "/api/bank-pairs/rows/" + row + "/answer",
                "{\"answer\":\""
                        + answer
                        + "\",\"withTransactionId\":"
                        + (with == null ? "null" : "\"" + with + "\"")
                        + "}");
    }

    /** Pair A, which no rule names, and pair B, an overdraft whose checking side the rule files. */
    private void twoMoves(boolean namesTheAccount) {
        bank("s1", "Saver").row("a1", daysAgo(1), "-200.00", "Transfer to Joint Checking");
        bank("k1", "Everyday").row("a2", daysAgo(1), "200.00", "Transfer from Joint Savings");
        bank("s1", "Saver")
                .row(
                        "b1",
                        daysAgo(1),
                        "-612.40",
                        namesTheAccount
                                ? "Overdraft: To Joint Checking 4412"
                                : "Overdraft to Joint Checking");
        bank("k1", "Everyday")
                .row("b2", daysAgo(1), "612.40", "Overdraft from Joint Savings Account");
    }

    // ------------------------------------------------------------------------- the cause

    @Test
    void pairAPairsAndPairBWhoseCheckingSideARuleFiledIsAskedAboutTheSavingsRow() {
        World world = world(false, false);
        overdraftRule(world);
        BigDecimal notInPlanBefore = figure(summary(world.home().owner()), "notInPlan");
        BigDecimal leftBefore = figure(summary(world.home().owner()), "left");
        twoMoves(false);
        sync(world);

        UUID a1 = rowIn(world.savings(), "a1");
        UUID a2 = rowIn(world.checking(), "a2");
        UUID b1 = rowIn(world.savings(), "b1");
        UUID b2 = rowIn(world.checking(), "b2");
        assertThat(groupOf(a1))
                .as("pair A, which no rule names")
                .isNotNull()
                .isEqualTo(groupOf(a2));
        assertThat(groupOf(b1)).as("pair B: the rule filed its checking side").isNull();
        assertThat(groupOf(b2)).isNull();
        assertThat(categoryOf(b2)).isNotNull();
        assertThat(categoryOf(b1)).isNull();
        // The savings row counts as spending until it is answered.
        assertThat(uncategorised(world.home().owner())).contains(b1.toString());
        assertThat(figure(summary(world.home().owner()), "notInPlan"))
                .isGreaterThan(notInPlanBefore);

        // Never silent: asked about the money that left, with its one candidate.
        JsonNode questions = overview(world.home().viewer()).get("questions");
        assertThat(questions).hasSize(1);
        JsonNode question = questions.get(0);
        assertThat(question.get("kind").asString()).isEqualTo("IS_TRANSFER");
        assertThat(question.get("row").get("transactionId").asString()).isEqualTo(b1.toString());
        assertThat(question.get("candidates")).hasSize(1);
        assertThat(question.get("candidates").get(0).get("transactionId").asString())
                .isEqualTo(b2.toString());
        assertThat(question.get("candidates").get(0).get("accountName").asString())
                .isEqualTo("Joint Checking");

        // A viewer reads it and is refused the answer.
        assertThat(answer(world.home().viewer(), b1, "PAIR", b2).status()).isEqualTo(403);
        assertThat(groupOf(b1)).isNull();

        ok(answer(world.home().member(), b1, "PAIR", b2));
        assertThat(groupOf(b1)).isNotNull().isEqualTo(groupOf(b2));
        assertThat(overview(world.home().owner()).get("questions")).isEmpty();
        assertThat(uncategorised(world.home().owner())).doesNotContain(b1.toString());
        // Pairing moves no money: each account's balance is its own rows, as before.
        assertThat(accountBalance(world.home().owner(), world.savings()))
                .isEqualByComparingTo("187.60");
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo("1812.40");
        // Neither move is in "Not in plan" or takes from what is left.
        assertThat(figure(summary(world.home().owner()), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);
        assertThat(figure(summary(world.home().owner()), "left")).isEqualByComparingTo(leftBefore);
    }

    // ------------------------------------------------------------------------- the fix

    @Test
    void aLineNamingTheOtherAccountsLastFourPairsEvenWhenARuleFiledOneSideAndUndoRestoresIt() {
        World world = world(true, false);
        UUID category = overdraftRule(world);
        BigDecimal notInPlanBefore = figure(summary(world.home().owner()), "notInPlan");
        twoMoves(true);
        sync(world);

        UUID b1 = rowIn(world.savings(), "b1");
        UUID b2 = rowIn(world.checking(), "b2");
        UUID payee =
                jdbc.queryForObject(
                        "SELECT unpaired_payee_id FROM transactions WHERE id = ?", UUID.class, b2);
        UUID outPayee =
                jdbc.queryForObject(
                        "SELECT unpaired_payee_id FROM transactions WHERE id = ?", UUID.class, b1);
        assertThat(outPayee).as("the savings row's payee is kept aside too").isNotNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT unpaired_category_id FROM transactions WHERE id = ?",
                                UUID.class,
                                b2))
                .isEqualTo(category);
        assertThat(groupOf(b1)).isNotNull().isEqualTo(groupOf(b2));
        assertThat(groupOf(rowIn(world.savings(), "a1"))).isNotNull();
        assertThat(count("bank_auto_pairs")).isEqualTo(2);
        assertThat(overview(world.home().owner()).get("questions")).isEmpty();
        assertThat(categoryOf(b2)).as("a transfer has no category").isNull();
        assertThat(payee).as("the bank's payee is kept aside").isNotNull();
        assertThat(figure(summary(world.home().owner()), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);
        assertThat(accountBalance(world.home().owner(), world.savings()))
                .isEqualByComparingTo("187.60");
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo("1812.40");

        // Undo: both rows exactly as they were, the rule's category and the payee included.
        String pair = null;
        for (JsonNode notice : overview(world.home().owner()).get("paired")) {
            if (notice.get("to").get("transactionId").asString().equals(b2.toString())) {
                pair = notice.get("id").asString();
            }
        }
        assertThat(pair).isNotNull();
        assertThat(world.home().viewer().post("/api/bank-pairs/" + pair + "/undo", "{}").status())
                .isEqualTo(403);
        ApiResponse undone = world.home().member().post("/api/bank-pairs/" + pair + "/undo", "{}");
        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(groupOf(b1)).isNull();
        assertThat(groupOf(b2)).isNull();
        assertThat(categoryOf(b2)).isEqualTo(category);
        assertThat(categoryOf(b1)).as("the savings row had none, and has none").isNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT payee_id FROM transactions WHERE id = ?", UUID.class, b2))
                .isEqualTo(payee);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT payee_id FROM transactions WHERE id = ?", UUID.class, b1))
                .isEqualTo(outPayee);
        for (UUID row : java.util.List.of(b1, b2)) {
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT unpaired_payee_id IS NULL AND unpaired_category_id IS NULL"
                                            + " FROM transactions WHERE id = ?",
                                    Boolean.class,
                                    row))
                    .as("nothing is left kept aside on %s", row)
                    .isTrue();
        }

        // Remembered: never paired again, and not asked about either.
        sync(world);
        assertThat(groupOf(b1)).isNull();
        assertThat(overview(world.home().owner()).get("questions")).isEmpty();
    }

    @Test
    void rowsAnEarlierMatcherLeftArePairedByTheNextSyncWithNoMigration() {
        World world = world(false, false);
        overdraftRule(world);
        twoMoves(true);
        sync(world);
        UUID b1 = rowIn(world.savings(), "b1");
        assertThat(groupOf(b1)).as("no last four known yet").isNull();

        // The household fills in the last four digits (an existing install: they were there, and
        // the matcher before 2026-12-30 did not read them). Nothing changes until the next sync.
        jdbc.update("UPDATE accounts SET last_four = '2201' WHERE id = ?", world.savings());
        jdbc.update("UPDATE accounts SET last_four = '4412' WHERE id = ?", world.checking());
        assertThat(groupOf(b1)).isNull();

        sync(world);
        assertThat(groupOf(b1)).isNotNull().isEqualTo(groupOf(rowIn(world.checking(), "b2")));
    }

    @Test
    void theOtherSideWrittenByAnEarlierSyncIsStillAPartner() {
        World world = world(false, false);
        bank("s1", "Saver").row("e1", daysAgo(2), "-75.00", "To checking");
        sync(world);
        UUID out = rowIn(world.savings(), "e1");
        assertThat(groupOf(out)).isNull();

        bank("k1", "Everyday").row("e2", daysAgo(2), "75.00", "From savings");
        sync(world);
        assertThat(groupOf(out)).isNotNull().isEqualTo(groupOf(rowIn(world.checking(), "e2")));
    }

    @Test
    void lastFourSharedByTwoLinkedAccountsIsNoEvidence() {
        World world = world(true, false);
        overdraftRule(world);
        // Another linked account with checking's last four: "4412" no longer names one account.
        jdbc.update("UPDATE accounts SET last_four = '4412' WHERE id = ?", world.savings());
        twoMoves(true);
        sync(world);

        UUID b1 = rowIn(world.savings(), "b1");
        assertThat(groupOf(b1)).isNull();
        assertThat(overview(world.home().owner()).get("questions")).hasSize(1);
    }

    @Test
    void aHandKeptCardWithTheSameLastFourMakesTheDigitsNoEvidence() {
        World world = world(true, false);
        overdraftRule(world);
        // A store card kept by hand, never linked, ending in checking's four.
        account(world.home().owner(), "Store Card", "CREDIT_CARD", "4412");
        twoMoves(true);
        sync(world);

        UUID b1 = rowIn(world.savings(), "b1");
        assertThat(groupOf(b1)).as("4412 names two accounts now").isNull();
        JsonNode questions = overview(world.home().owner()).get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.get(0).get("kind").asString()).isEqualTo("IS_TRANSFER");
        assertThat(questions.get(0).get("row").get("transactionId").asString())
                .isEqualTo(b1.toString());
    }

    @Test
    void aPairOfSyncedRowsSplitByHandIsNeverPairedAgain() {
        World world = world(false, false);
        bank("s1", "Saver").row("h1", daysAgo(2), "-90.00", "To checking");
        bank("k1", "Everyday").row("h2", daysAgo(2), "90.00", "From savings");
        sync(world);
        UUID out = rowIn(world.savings(), "h1");
        UUID in = rowIn(world.checking(), "h2");
        UUID group = groupOf(out);
        assertThat(group).isNotNull();
        // Forget the matcher's own record: as if the person had paired the two by hand.
        jdbc.update("DELETE FROM bank_auto_pairs");

        long version = world.home().owner().get("/api/transfers/" + group).numberField("version");
        ApiResponse split =
                world.home()
                        .member()
                        .post(
                                "/api/transfers/" + group + "/split",
                                "{\"version\":" + version + "}");
        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(groupOf(out)).isNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_auto_pairs WHERE out_transaction_id = ?"
                                        + " AND in_transaction_id = ? AND undone_at IS NOT NULL",
                                Long.class,
                                out,
                                in))
                .isEqualTo(1);

        sync(world);
        assertThat(groupOf(out)).as("a split by hand is remembered").isNull();
        assertThat(overview(world.home().owner()).get("questions")).isEmpty();
        assertThat(overview(world.home().owner()).get("paired")).isEmpty();
    }

    @Test
    void aViewerIsRefusedIsThisATransferOnTheBearerTransportToo() {
        World world = world(false, false);
        overdraftRule(world);
        twoMoves(false);
        sync(world);
        UUID b1 = rowIn(world.savings(), "b1");
        UUID b2 = rowIn(world.checking(), "b2");

        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Viewer phone");
        assertThat(answer(viewerPhone, b1, "PAIR", b2).status()).isEqualTo(403);
        assertThat(groupOf(b1)).isNull();
        assertThat(count("bank_row_answers")).isZero();
    }

    @Test
    void aCandidateFromAnotherHouseholdPairsNothing() {
        World world = world(false, false);
        overdraftRule(world);
        twoMoves(false);
        sync(world);
        UUID b1 = rowIn(world.savings(), "b1");
        UUID theirs = seedTheirSyncedRow();
        try {
            ApiResponse refused = answer(world.home().owner(), b1, "PAIR", theirs);
            assertThat(refused.status()).as(refused.body()).isIn(404, 409);
            assertThat(groupOf(b1)).isNull();
            assertThat(groupOf(theirs)).isNull();
            assertThat(count("bank_auto_pairs")).isEqualTo(1);
        } finally {
            jdbc.update(
                    "DELETE FROM households WHERE id = (SELECT household_id FROM transactions"
                            + " WHERE id = ?)",
                    theirs);
            jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
        }
    }

    /** Another household's synced +612.40, in plain SQL. */
    private UUID seedTheirSyncedRow() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID checking = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Theirs', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Their checking',"
                                            + " 'CHECKING', 'GBP', 0)",
                                    checking,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount, external_id) VALUES (?, ?, ?, ?::date,"
                                            + " 612.40, ?)",
                                    row,
                                    household,
                                    checking,
                                    day(1),
                                    "sfin1:" + "6".repeat(64));
                        });
        return row;
    }

    @Test
    void twoEqualDepositsAreAskedAboutNeverGuessed() {
        Household home = seedHousehold();
        UUID savings = account(home.owner(), "Joint Savings", "SAVINGS", "2201");
        UUID checking = account(home.owner(), "Joint Checking", "CHECKING", "4412");
        UUID pot = account(home.owner(), "Holiday Pot", "SAVINGS", "7781");
        bank("s1", "Saver").row("t1", daysAgo(1), "-50.00", "To Joint Checking 4412");
        bank("k1", "Everyday").row("t2", daysAgo(1), "50.00", "From savings");
        bank("h1", "Pot").row("t3", daysAgo(1), "50.00", "From savings");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        link("s1", savings, day(30)),
                        link("k1", checking, day(30)),
                        link("h1", pot, day(30))));
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(groupOf(rowIn(savings, "t1"))).isNull();
        assertThat(groupOf(rowIn(checking, "t2"))).isNull();
        JsonNode questions = overview(home.owner()).get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.get(0).get("kind").asString()).isEqualTo("WHICH_ACCOUNT");
        assertThat(questions.get(0).get("row").get("transactionId").asString())
                .isEqualTo(rowIn(savings, "t1").toString());
        assertThat(questions.get(0).get("candidates")).hasSize(2);
    }

    // ------------------------------------------------------------------------- card payments

    /** Home's figures for the month {@code daysAgo} falls in. */
    private static JsonNode summaryOf(ApiClient client, int daysAgo) {
        return JSON.readTree(
                ok(client.get("/api/periods/" + day(daysAgo).substring(0, 7) + "/summary")).body());
    }

    @Test
    void aBanksCardPaymentLineWaitsForTheLinkedCardsSideThenPairs() {
        World world = world(false, true);
        BigDecimal notInPlanBefore = figure(summaryOf(world.home().owner(), 1), "notInPlan");
        BigDecimal leftBefore = figure(summaryOf(world.home().owner(), 1), "left");
        bank("k1", "Everyday").row("c0", daysAgo(1), "-184.20", "Northbank Credit Card");
        sync(world);
        UUID out = rowIn(world.checking(), "c0");
        // The owner's decision: while it waits for the card's side it is not spending.
        assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);
        assertThat(figure(summaryOf(world.home().owner(), 1), "left"))
                .isEqualByComparingTo(leftBefore);

        JsonNode waiting = overview(world.home().viewer()).get("waiting");
        assertThat(waiting).hasSize(1);
        assertThat(waiting.get(0).get("row").get("transactionId").asString())
                .isEqualTo(out.toString());
        assertThat(waiting.get(0).get("side").asString()).isEqualTo("BANK");
        assertThat(waiting.get(0).get("state").asString()).isEqualTo("WAITING");
        // Waiting is never "paid from outside": that answer is the card side's.
        assertThat(answer(world.home().owner(), out, "OUTSIDE", null).status()).isEqualTo(409);

        bank("c1", "Card").row("c9", daysAgo(0), "184.20", "PAYMENT THANK YOU");
        sync(world);
        assertThat(groupOf(out)).isNotNull().isEqualTo(groupOf(rowIn(world.card(), "c9")));
        assertThat(overview(world.home().owner()).get("waiting")).isEmpty();
        // Paired, it is a transfer: still not spending, and Left is as before.
        assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);
        assertThat(figure(summaryOf(world.home().owner(), 1), "left"))
                .isEqualByComparingTo(leftBefore);
        assertThat(accountBalance(world.home().owner(), world.checking()))
                .isEqualByComparingTo("815.80");
        assertThat(accountBalance(world.home().owner(), world.card()))
                .isEqualByComparingTo("184.20");
    }

    @Test
    void pastTheWindowTheBanksSideCountsAgainAndAPaymentWordAloneNeverWaits() {
        World world = world(false, true);
        BigDecimal oldMonthBefore = figure(summaryOf(world.home().owner(), 7), "notInPlan");
        BigDecimal thisMonthBefore = figure(summaryOf(world.home().owner(), 1), "notInPlan");
        BigDecimal oldLeftBefore = figure(summaryOf(world.home().owner(), 7), "left");
        BigDecimal thisLeftBefore = figure(summaryOf(world.home().owner(), 1), "left");
        // Six days past: the card's side never came, so it is an ordinary outflow again.
        bank("k1", "Everyday").row("c7", daysAgo(7), "-184.20", "Northbank Credit Card");
        // A utility says PAYMENT too, but names no card: never waiting, always counted.
        bank("k1", "Everyday").row("u1", daysAgo(1), "-80.00", "CITY POWER PAYMENT");
        sync(world);

        assertThat(overview(world.home().owner()).get("waiting")).isEmpty();
        if (day(7).substring(0, 7).equals(day(1).substring(0, 7))) {
            assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                    .isEqualByComparingTo(thisMonthBefore.add(new BigDecimal("264.20")));
            assertThat(figure(summaryOf(world.home().owner(), 1), "left"))
                    .isEqualByComparingTo(thisLeftBefore.subtract(new BigDecimal("264.20")));
        } else {
            assertThat(figure(summaryOf(world.home().owner(), 7), "notInPlan"))
                    .isEqualByComparingTo(oldMonthBefore.add(new BigDecimal("184.20")));
            assertThat(figure(summaryOf(world.home().owner(), 7), "left"))
                    .isEqualByComparingTo(oldLeftBefore.subtract(new BigDecimal("184.20")));
            assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                    .isEqualByComparingTo(thisMonthBefore.add(new BigDecimal("80.00")));
            assertThat(figure(summaryOf(world.home().owner(), 1), "left"))
                    .isEqualByComparingTo(thisLeftBefore.subtract(new BigDecimal("80.00")));
        }
    }

    @Test
    void aGenericCardNameAnInstitutionOnlyLineAndALoanLineAreNeverHeld() {
        World world = world(false, true);
        BigDecimal notInPlanBefore = figure(summaryOf(world.home().owner(), 1), "notInPlan");
        BigDecimal leftBefore = figure(summaryOf(world.home().owner(), 1), "left");
        // The bank calls the card "Card": a merchant line saying CARD names no card.
        bank("k1", "Everyday").row("g1", daysAgo(1), "-42.10", "CARD PAYMENT TO TESCO STORES");
        // Names the card's bank only: a payment to anything there.
        bank("k1", "Everyday").row("g2", daysAgo(1), "-30.00", "NORTHBANK ONLINE PMT");
        // Names the card, but about a loan.
        bank("k1", "Everyday").row("g3", daysAgo(1), "-250.00", "NORTHBANK CARD LOAN PAYMENT");
        sync(world);

        assertThat(overview(world.home().owner()).get("waiting")).isEmpty();
        assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore.add(new BigDecimal("322.10")));
        assertThat(figure(summaryOf(world.home().owner(), 1), "left"))
                .isEqualByComparingTo(leftBefore.subtract(new BigDecimal("322.10")));
    }

    @Test
    void filingAWaitingRowUnderACategoryCountsItAgain() {
        World world = world(false, true);
        BigDecimal notInPlanBefore = figure(summaryOf(world.home().owner(), 1), "notInPlan");
        bank("k1", "Everyday").row("c0", daysAgo(1), "-184.20", "Northbank Credit Card");
        sync(world);
        UUID out = rowIn(world.checking(), "c0");
        assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);

        long version = world.home().owner().get("/api/transactions/" + out).numberField("version");
        ApiResponse filed =
                world.home()
                        .owner()
                        .patch(
                                "/api/transactions/" + out,
                                "{\"version\":%d,\"categoryId\":\"%s\"}"
                                        .formatted(version, seededCategoryId("Groceries")));
        assertThat(filed.status()).as(filed.body()).isEqualTo(200);

        assertThat(overview(world.home().owner()).get("waiting")).isEmpty();
        assertThat(figure(summaryOf(world.home().owner(), 1), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore.add(new BigDecimal("184.20")));
    }

    @Test
    void theWeeklyCheckInCountsAWaitingCardPaymentAsSpending() {
        World world = world(false, true);
        BigDecimal notInPlanBefore = figure(summaryOf(world.home().owner(), 0), "notInPlan");
        bank("k1", "Everyday").row("c0", daysAgo(0), "-184.20", "Northbank Credit Card");
        sync(world);
        assertThat(overview(world.home().owner()).get("waiting")).hasSize(1);
        // Held out of What's left...
        assertThat(figure(summaryOf(world.home().owner(), 0), "notInPlan"))
                .isEqualByComparingTo(notInPlanBefore);

        // ...but the check-in counts it, so the week's surplus can only be under-stated.
        JsonNode checkIn =
                JSON.readTree(ok(world.home().owner().get("/api/check-ins/current")).body());
        JsonNode spending = null;
        for (JsonNode step : checkIn.get("steps")) {
            if (step.hasNonNull("weekSpending")) {
                spending = step.get("weekSpending");
            }
        }
        assertThat(spending).as(checkIn.toString()).isNotNull();
        assertThat(new BigDecimal(spending.get("amount").asString()))
                .isGreaterThanOrEqualTo(new BigDecimal("184.20"));
    }

    @Test
    void aBankSideWaitingForItsCardIsNotAnsweredSoTheCardIsNeverAskedPaidFromOutside() {
        World world = world(false, true);
        bank("k1", "Everyday").row("c0", daysAgo(1), "-184.20", "Northbank Credit Card");
        sync(world);
        UUID out = rowIn(world.checking(), "c0");

        ApiResponse none = answer(world.home().owner(), out, "NONE", null);
        assertThat(none.status()).as(none.body()).isEqualTo(409);
        assertThat(count("bank_row_answers")).isZero();

        bank("c1", "Card").row("c9", daysAgo(0), "184.20", "PAYMENT THANK YOU");
        sync(world);
        UUID card = rowIn(world.card(), "c9");
        assertThat(groupOf(out)).isNotNull().isEqualTo(groupOf(card));
        assertThat(answer(world.home().owner(), card, "OUTSIDE", null).status()).isEqualTo(409);
    }

    @Test
    void aBankRowARuleFiledThatReadsAsACardPaymentStillPairsIntoTheCard() {
        World world = world(false, true);
        ApiResponse rule =
                world.home()
                        .owner()
                        .post(
                                "/api/rules",
                                """
                                {"matchKind":"CONTAINS","matchText":"credit crd","categoryId":"%s"}
                                """
                                        .formatted(seededCategoryId("Groceries")));
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        bank("k1", "Everyday").row("c0", daysAgo(1), "-184.20", "ACH: NORTHBANK CREDIT CRD");
        bank("c1", "Card").row("c9", daysAgo(1), "184.20", "PAYMENT THANK YOU");
        sync(world);

        UUID out = rowIn(world.checking(), "c0");
        assertThat(groupOf(out)).isNotNull().isEqualTo(groupOf(rowIn(world.card(), "c9")));
    }
}
