package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.BankPairRoutes;
import com.budgetowl.api.CoversMoneyWrites;
import com.budgetowl.api.NeedsYouCounts;
import com.budgetowl.bankpair.service.BankPairService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Card payments and transfers matched between bank-linked accounts after a sync (ADR-0082,
 * bank-connections.md rule 28c): over real HTTP, with the fake bank.
 */
@CoversMoneyWrites(
        value = {
            "BankPairService#afterSync",
            "BankPairService#answer",
            "BankPairService#pairAutomatically",
            "BankPairService#undo"
        },
        writers = {com.budgetowl.bankpair.service.BankPairService.class})
class BankPairIT extends BankTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired BankPairService pairs;

    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private record Linked(
            Household home, UUID connection, UUID checking, UUID savings, UUID card) {}

    /** Checking, savings and a card, each linked to its own bank account, after a first sync. */
    private Linked linked() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID savings = createAccount(home.owner(), "Savings", null);
        UUID card = account(home.owner(), "Citi", "CREDIT_CARD", "GBP", "0.00");
        bank("b1", "Everyday");
        bank("b2", "Saver");
        bank("c1", "Card");
        UUID connection = connect(home.owner());
        listBankAccounts(home.owner(), connection);
        ok(
                save(
                        home.owner(),
                        connection,
                        link("b1", checking, day(30)),
                        link("b2", savings, day(30)),
                        link("c1", card, day(30))));
        return new Linked(home, connection, checking, savings, card);
    }

    private void sync(Linked linked) {
        forgetQuota();
        ok(syncNow(linked.home().owner(), linked.connection()));
    }

    private UUID account(
            ApiClient client, String name, String type, String currency, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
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

    private JsonNode overview(ApiClient client) {
        return JSON.readTree(ok(client.get("/api/bank-pairs")).body());
    }

    private ApiResponse answer(ApiClient client, UUID row, String answer, UUID with) {
        return client.post(
                "/api/bank-pairs/rows/" + row + "/answer",
                "{\"answer\":\""
                        + answer
                        + "\",\"withTransactionId\":"
                        + (with == null ? "null" : "\"" + with + "\"")
                        + "}");
    }

    private long unpaidItems(ApiClient client, UUID card) {
        return JSON.readTree(ok(client.get("/api/accounts/" + card + "/card")).body())
                .get("unpaidCount")
                .asLong();
    }

    // ------------------------------------------------------------------------- automatic

    @Test
    void theCardsPaymentArrivesFirstAndIsPairedWhenTheBanksSideComesTwoDaysLater() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "500.00", "PAYMENT THANK YOU");
        sync(linked);

        UUID credit = rowIn(linked.card(), "p1");
        JsonNode waiting = overview(linked.home().viewer()).get("waiting");
        assertThat(waiting).hasSize(1);
        assertThat(waiting.get(0).get("state").asString()).isEqualTo("WAITING");
        assertThat(waiting.get(0).get("row").get("transactionId").asString())
                .isEqualTo(credit.toString());

        bank("b1", "Everyday").row("o1", daysAgo(1), "-500.00", "CITI EPAYMENT");
        sync(linked);

        UUID outflow = rowIn(linked.checking(), "o1");
        assertThat(groupOf(credit)).isNotNull().isEqualTo(groupOf(outflow));
        assertThat(accountBalance(linked.home().owner(), linked.card()))
                .isEqualByComparingTo("500.00");
        assertThat(accountBalance(linked.home().owner(), linked.checking()))
                .isEqualByComparingTo("-400.00");
        // Each leg keeps the date its bank gave it.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date FROM transactions WHERE id = ?",
                                String.class,
                                outflow))
                .isEqualTo(day(1));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date FROM transactions WHERE id = ?", String.class, credit))
                .isEqualTo(day(3));

        JsonNode now = overview(linked.home().viewer());
        assertThat(now.get("waiting")).isEmpty();
        assertThat(now.get("paired")).hasSize(1);
        JsonNode notice = now.get("paired").get(0);
        assertThat(notice.get("cardPayment").asBoolean()).isTrue();
        assertThat(notice.get("from").get("accountName").asString()).isEqualTo("Checking");
        assertThat(notice.get("to").get("accountName").asString()).isEqualTo("Citi");
        assertThat(notice.get("amount").asString()).isEqualTo("500.0000");

        // Neither side is income or spending any more.
        JsonNode report =
                JSON.readTree(
                        ok(linked.home()
                                        .owner()
                                        .get(
                                                "/api/reports/income-and-spending?from="
                                                        + day(40).substring(0, 7)
                                                        + "&to="
                                                        + day(0).substring(0, 7)))
                                .body());
        assertThat(report.toString()).doesNotContain("500.0000");

        // A sync again changes nothing.
        sync(linked);
        assertThat(count("bank_auto_pairs")).isEqualTo(1);
        assertThat(groupOf(credit)).isEqualTo(groupOf(outflow));
    }

    @Test
    void aSplitRowIsNeitherPairedNorAskedAbout() {
        // #96 with #162: a split row is several categories' spending; pairing it would break the
        // lines' sum, so the matcher never takes it as a candidate, and never asks about it.
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "500.00", "PAYMENT THANK YOU");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        long version =
                linked.home().owner().get("/api/transactions/" + credit).numberField("version");
        ApiResponse split =
                linked.home()
                        .owner()
                        .patch(
                                "/api/transactions/" + credit,
                                ("{\"version\":%d,\"splits\":[{\"amount\":\"300.00\",\"categoryId\":null},"
                                                + "{\"amount\":\"200.00\",\"categoryId\":null}]}")
                                        .formatted(version));
        assertThat(split.status()).as(split.body()).isEqualTo(200);

        bank("b1", "Everyday").row("o1", daysAgo(1), "-500.00", "CITI EPAYMENT");
        sync(linked);

        assertThat(groupOf(credit)).isNull();
        assertThat(groupOf(rowIn(linked.checking(), "o1"))).isNull();
        assertThat(count("bank_auto_pairs")).isZero();
        assertThat(overview(linked.home().viewer()).toString()).doesNotContain(credit.toString());
        assertThat(accountBalance(linked.home().owner(), linked.card()))
                .isEqualByComparingTo("500.00");
    }

    @Test
    void aRowADebtPaymentNamesIsNeitherPairedNorAskedAbout() {
        // #170 with #162: a synced row "Match to a bill or debt" made a loan's payment is that
        // payment's money, so the matcher never takes it as half of a transfer.
        Linked linked = linked();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-80.00", "TO SAVINGS");
        sync(linked);
        UUID out = rowIn(linked.checking(), "o1");
        UUID loan =
                UUID.fromString(
                        ok(linked.home()
                                        .owner()
                                        .post(
                                                "/api/debts",
                                                """
                                                {"name":"Car loan","kind":"INSTALLMENT",
                                                 "type":"CAR_LOAN","balance":"5000.00",
                                                 "balanceDate":"%s","apr":"6","minimumPayment":"80"}
                                                """
                                                        .formatted(day(30))))
                                .stringField("id"));
        ApiResponse linkedPayment =
                linked.home()
                        .owner()
                        .post(
                                "/api/debts/" + loan + "/payments",
                                ("{\"paidDate\":\"%s\",\"amount\":\"80.00\","
                                                + "\"transactionId\":\"%s\",\"recordTransaction\":false}")
                                        .formatted(day(2), out));
        assertThat(linkedPayment.status()).as(linkedPayment.body()).isEqualTo(201);

        bank("b2", "Saver").row("i1", daysAgo(1), "80.00", "FROM CHECKING");
        sync(linked);

        assertThat(groupOf(out)).isNull();
        assertThat(count("bank_auto_pairs")).isZero();
        assertThat(overview(linked.home().viewer()).toString()).doesNotContain(out.toString());
    }

    @Test
    void aTransferToSavingsPairsTooAndATypedRowNeverDoes() {
        Linked linked = linked();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-80.00", "TO SAVINGS");
        bank("b2", "Saver").row("i1", daysAgo(1), "80.00", "FROM CHECKING");
        createTransaction(linked.home().owner(), linked.savings(), day(1), "-30.00", null);
        createTransaction(linked.home().owner(), linked.checking(), day(1), "30.00", null);
        sync(linked);

        assertThat(groupOf(rowIn(linked.checking(), "o1")))
                .isNotNull()
                .isEqualTo(groupOf(rowIn(linked.savings(), "i1")));
        assertThat(count("bank_auto_pairs")).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isEqualTo(2);
    }

    @Test
    void neverPairsOutsideTheWindowAReconciledRowOrAnArchivedAccount() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(9), "60.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(2), "-60.00", "CARD");
        bank("c1", "Card").row("p2", daysAgo(2), "70.00", "PAYMENT");
        sync(linked);
        jdbc.update(
                "UPDATE transactions SET status = 'RECONCILED' WHERE id = ?",
                rowIn(linked.card(), "p2"));
        bank("b1", "Everyday").row("o2", daysAgo(1), "-70.00", "CARD");
        bank("b2", "Saver").row("i3", daysAgo(1), "20.00", "IN");
        bank("b1", "Everyday").row("o3", daysAgo(1), "-20.00", "OUT");
        jdbc.update("UPDATE accounts SET archived = true WHERE id = ?", linked.savings());
        sync(linked);

        assertThat(count("bank_auto_pairs")).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    // ------------------------------------------------------------------------- the question

    @Test
    void twoPossiblePayersAskAndTheChoicePairsThem() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "250.00", "PAYMENT THANK YOU");
        bank("b1", "Everyday").row("o1", daysAgo(2), "-250.00", "CARD");
        bank("b2", "Saver").row("o2", daysAgo(1), "-250.00", "CARD");
        sync(linked);

        assertThat(count("bank_auto_pairs")).isZero();
        UUID credit = rowIn(linked.card(), "p1");
        JsonNode questions = overview(linked.home().owner()).get("questions");
        assertThat(questions).hasSize(1);
        JsonNode question = questions.get(0);
        assertThat(question.get("row").get("transactionId").asString())
                .isEqualTo(credit.toString());
        List<String> names = new ArrayList<>();
        question.get("candidates").forEach(c -> names.add(c.get("accountName").asString()));
        // Closest date first: checking is a day from the credit, savings two.
        assertThat(names).containsExactly("Checking", "Savings");
        assertThat(
                        NeedsYouCounts.assertSummaryMatchesReads(linked.home().viewer())
                                .get("pairQuestions")
                                .asLong())
                .isEqualTo(1);

        UUID fromSavings = rowIn(linked.savings(), "o2");
        assertThat(answer(linked.home().viewer(), credit, "PAIR", fromSavings).status())
                .isEqualTo(403);
        UUID checkingRow = rowIn(linked.checking(), "o1");
        ApiResponse wrong = answer(linked.home().member(), credit, "PAIR", UUID.randomUUID());
        assertThat(wrong.status()).isEqualTo(409);
        assertThat(wrong.body()).contains("bank-pair-stale");

        ApiResponse chosen = ok(answer(linked.home().member(), credit, "PAIR", fromSavings));
        assertThat(chosen.stringField("transferGroupId")).isEqualTo(groupOf(credit).toString());
        assertThat(groupOf(fromSavings)).isEqualTo(groupOf(credit));
        assertThat(groupOf(checkingRow)).isNull();
        JsonNode after = overview(linked.home().owner());
        assertThat(after.get("questions")).isEmpty();
        assertThat(
                        NeedsYouCounts.assertSummaryMatchesReads(linked.home().owner())
                                .get("pairQuestions")
                                .asLong())
                .isZero();
        // A choice is not announced: the person made it.
        assertThat(after.get("paired")).isEmpty();
    }

    @Test
    void noneOfTheseStopsAskingAndNeverPairsTheRow() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "250.00", "PAYMENT THANK YOU");
        bank("b1", "Everyday").row("o1", daysAgo(2), "-250.00", "CARD");
        bank("b2", "Saver").row("o2", daysAgo(1), "-250.00", "CARD");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");

        ok(answer(linked.home().owner(), credit, "NONE", null));
        sync(linked);

        JsonNode after = overview(linked.home().owner());
        assertThat(after.get("questions")).isEmpty();
        assertThat(after.get("waiting")).isEmpty();
        assertThat(groupOf(credit)).isNull();
        assertThat(answer(linked.home().owner(), credit, "NONE", null).status()).isEqualTo(409);

        // Taken back, it is asked again.
        assertThat(
                        linked.home()
                                .viewer()
                                .delete("/api/bank-pairs/rows/" + credit + "/answer")
                                .status())
                .isEqualTo(403);
        assertThat(
                        linked.home()
                                .owner()
                                .delete("/api/bank-pairs/rows/" + credit + "/answer")
                                .status())
                .isEqualTo(204);
        assertThat(overview(linked.home().owner()).get("questions")).hasSize(1);
        assertThat(
                        linked.home()
                                .owner()
                                .delete("/api/bank-pairs/rows/" + credit + "/answer")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void aCardPaymentNobodyMatchedIsAskedAboutAndMarkingItFromOutsidePaysNothing() {
        Linked linked = linked();
        UUID debt = manualDebt(linked.home().owner(), linked.card());
        bank("c1", "Card")
                .row("s1", daysAgo(12), "-60.00", "GROCER")
                .row("p1", daysAgo(8), "90.00", "ONLINE PAYMENT");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        BigDecimal card = accountBalance(linked.home().owner(), linked.card());
        BigDecimal checking = accountBalance(linked.home().owner(), linked.checking());
        String debtBalance = debtBalance(linked.home().owner(), debt);

        JsonNode waiting = overview(linked.home().owner()).get("waiting");
        assertThat(waiting.get(0).get("state").asString()).isEqualTo("ASK");
        assertThat(uncategorised(linked.home().owner())).contains(credit.toString());
        assertThat(
                        NeedsYouCounts.assertSummaryMatchesReads(linked.home().owner())
                                .get("paidFromOutside")
                                .asLong())
                .isEqualTo(1);

        assertThat(answer(linked.home().owner(), credit, "PAIR", null).status()).isEqualTo(409);
        ok(answer(linked.home().owner(), credit, "OUTSIDE", null));

        assertThat(overview(linked.home().owner()).get("waiting")).isEmpty();
        assertThat(uncategorised(linked.home().owner())).doesNotContain(credit.toString());
        // The owner's decision: it answers the question and nothing else. The card's charges stay
        // unpaid, no debt payment is logged, and no balance moves.
        assertThat(unpaidItems(linked.home().owner(), linked.card())).isEqualTo(1);
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(linked.home().owner(), debt)).isEqualTo(debtBalance);
        assertThat(accountBalance(linked.home().owner(), linked.card())).isEqualByComparingTo(card);
        assertThat(accountBalance(linked.home().owner(), linked.checking()))
                .isEqualByComparingTo(checking);
        assertThat(groupOf(credit)).isNull();
    }

    private String uncategorised(ApiClient client) {
        return ok(client.get("/api/transactions?uncategorised=true&size=100")).body();
    }

    // ------------------------------------------------------------------------- undo

    @Test
    void undoPutsBothRowsBackExactlyAndTheyAreNeverPairedAgain() {
        Linked linked = linked();
        bank("b1", "Everyday").row("o1", daysAgo(2), "-500.00", "CITI EPAYMENT");
        sync(linked);
        UUID outflow = rowIn(linked.checking(), "o1");
        UUID category = seededCategoryId("Groceries");
        jdbc.update("UPDATE transactions SET category_id = ? WHERE id = ?", category, outflow);
        UUID payee =
                jdbc.queryForObject(
                        "SELECT payee_id FROM transactions WHERE id = ?", UUID.class, outflow);
        assertThat(payee).isNotNull();

        bank("c1", "Card").row("p1", daysAgo(1), "500.00", "PAYMENT THANK YOU");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        assertThat(groupOf(outflow)).isNotNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT category_id FROM transactions WHERE id = ?",
                                UUID.class,
                                outflow))
                .isNull();

        String id = overview(linked.home().owner()).get("paired").get(0).get("id").asString();
        assertThat(linked.home().viewer().post("/api/bank-pairs/" + id + "/undo", "{}").status())
                .isEqualTo(403);
        ApiClient noCsrf = signIn(MEMBER_EMAIL, MEMBER_SECRET).withoutCsrfToken();
        assertThat(noCsrf.post("/api/bank-pairs/" + id + "/undo", "{}").status()).isEqualTo(403);
        assertThat(linked.home().member().post("/api/bank-pairs/" + id + "/undo", "{}").status())
                .isEqualTo(204);

        assertThat(groupOf(outflow)).isNull();
        assertThat(groupOf(credit)).isNull();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT category_id FROM transactions WHERE id = ?",
                                UUID.class,
                                outflow))
                .isEqualTo(category);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT payee_id FROM transactions WHERE id = ?",
                                UUID.class,
                                outflow))
                .isEqualTo(payee);
        assertThat(accountBalance(linked.home().owner(), linked.checking()))
                .isEqualByComparingTo("-400.00");
        assertThat(overview(linked.home().owner()).get("paired")).isEmpty();

        sync(linked);
        assertThat(groupOf(outflow)).as("an undone pair is never made again").isNull();
        assertThat(linked.home().member().post("/api/bank-pairs/" + id + "/undo", "{}").status())
                .isEqualTo(404);
    }

    @Test
    void aPairOnACardSettlesItLikeAnyCardPaymentAndUndoTakesItBack() {
        Linked linked = linked();
        UUID debt = manualDebt(linked.home().owner(), linked.card());
        String debtBefore = debtBalance(linked.home().owner(), debt);
        bank("c1", "Card")
                .row("s1", daysAgo(10), "-120.00", "GROCER")
                .row("s2", daysAgo(9), "-80.00", "FUEL");
        sync(linked);
        assertThat(unpaidItems(linked.home().owner(), linked.card())).isEqualTo(2);

        bank("c1", "Card").row("p1", daysAgo(3), "200.00", "PAYMENT THANK YOU");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-200.00", "CITI EPAYMENT");
        sync(linked);

        assertThat(unpaidItems(linked.home().owner(), linked.card())).isZero();
        assertThat(count("card_settlement_allocations")).isEqualTo(2);
        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(debtBalance(linked.home().owner(), debt)).isNotEqualTo(debtBefore);
        assertThat(accountBalance(linked.home().owner(), linked.card()))
                .isEqualByComparingTo("0.00");
        assertThat(accountBalance(linked.home().owner(), linked.checking()))
                .isEqualByComparingTo("-100.00");

        String id = onlyPair(linked.home().owner());
        assertThat(linked.home().owner().post("/api/bank-pairs/" + id + "/undo", "{}").status())
                .isEqualTo(204);

        assertThat(unpaidItems(linked.home().owner(), linked.card())).isEqualTo(2);
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(debtBalance(linked.home().owner(), debt)).isEqualTo(debtBefore);
        // The rows stay: undo moves no money, so both balances are as they were.
        assertThat(accountBalance(linked.home().owner(), linked.card()))
                .isEqualByComparingTo("0.00");
        assertThat(accountBalance(linked.home().owner(), linked.checking()))
                .isEqualByComparingTo("-100.00");
        assertThat(groupOf(rowIn(linked.card(), "p1"))).isNull();
    }

    /**
     * #176, G4: a card's bill named on the bank statement never claims the bank side of the card's
     * payment. The sync pairs first, then the bill matcher decides what is left, and the card
     * payment marks the card's bill itself.
     */
    @Test
    void aCardsBillWithAStatementNameNeverClaimsTheBankSideOfTheCardsPayment() {
        Linked linked = linked();
        ApiClient owner = linked.home().owner();
        ApiResponse bill =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Citi autopay","expectedAmount":"200.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(java.time.LocalDate.parse(day(2)).getDayOfMonth()));
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);
        UUID billId = UUID.fromString(bill.stringField("id"));
        ok(
                owner.put(
                        "/api/bills/" + billId + "/statement-names",
                        "{\"names\":[{\"matchText\":\"CITI EPAYMENT\"}]}"));
        ApiResponse made =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Citi","kind":"CREDIT_CARD","balance":"1000.00","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"25.00","accountId":"%s","billId":"%s"}
                        """
                                .formatted(day(20), linked.card(), billId));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        bank("c1", "Card").row("s1", daysAgo(10), "-200.00", "GROCER");
        sync(linked);

        // Both sides arrive in one sync: the bank's, named like the bill, and the card's.
        bank("c1", "Card").row("p1", daysAgo(2), "200.00", "PAYMENT THANK YOU");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-200.00", "CITI EPAYMENT");
        sync(linked);

        UUID outflow = rowIn(linked.checking(), "o1");
        assertThat(groupOf(outflow)).as("paired, not claimed by the bill").isNotNull();
        assertThat(unpaidItems(owner, linked.card())).as("the card is paid").isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_match_outcomes WHERE transaction_id = ?",
                                Long.class,
                                outflow))
                .as("the bill matcher never decided the bank side")
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM bill_occurrences WHERE bill_id = ?",
                                String.class,
                                billId))
                .as("the card payment marked the card's bill")
                .isEqualTo("PAID");
    }

    /** A debt tracked by hand and held at the card: a card payment logs a payment against it. */
    private UUID manualDebt(ApiClient client, UUID card) {
        ApiResponse made =
                client.post(
                        "/api/debts",
                        """
                        {"name":"Citi","kind":"CREDIT_CARD","balance":"1000.00","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"25.00","accountId":"%s","billId":null}
                        """
                                .formatted(day(20), card));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private String debtBalance(ApiClient client, UUID debt) {
        return ok(client.get("/api/debts/" + debt)).stringField("balance");
    }

    @Test
    void dismissingHidesTheLineAndLeavesThePair() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "40.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-40.00", "CARD");
        sync(linked);
        String id = overview(linked.home().owner()).get("paired").get(0).get("id").asString();
        String body = "{\"ids\":[\"" + id + "\",\"" + UUID.randomUUID() + "\"]}";

        assertThat(linked.home().viewer().post("/api/bank-pairs/dismiss", body).status())
                .isEqualTo(403);
        assertThat(linked.home().owner().post("/api/bank-pairs/dismiss", "{\"ids\":[]}").status())
                .isEqualTo(400);
        assertThat(linked.home().owner().post("/api/bank-pairs/dismiss", body).status())
                .isEqualTo(204);

        assertThat(overview(linked.home().owner()).get("paired")).isEmpty();
        assertThat(groupOf(rowIn(linked.card(), "p1"))).isNotNull();
    }

    // ------------------------------------------------------------------------- the race

    @Test
    void concurrentMatchesPairOnce() throws Exception {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "75.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-75.00", "CARD");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        // Undo what the sync paired by hand, forgetting it, so the rows are fresh again.
        String id = overview(linked.home().owner()).get("paired").get(0).get("id").asString();
        ok(linked.home().owner().post("/api/bank-pairs/" + id + "/undo", "{}"));
        jdbc.update("DELETE FROM bank_auto_pairs");
        assertThat(groupOf(credit)).isNull();

        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?",
                        UUID.class,
                        linked.card());
        UUID connection = linked.connection();
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Void>> running = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            running.add(
                    CompletableFuture.runAsync(
                            () -> {
                                try {
                                    start.await(10, TimeUnit.SECONDS);
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                }
                                pairs.afterSync(household, connection, null);
                            }));
        }
        start.countDown();
        for (CompletableFuture<Void> one : running) {
            one.get(30, TimeUnit.SECONDS);
        }

        assertThat(count("bank_auto_pairs")).isEqualTo(1);
        assertThat(groupOf(credit)).isNotNull().isEqualTo(groupOf(rowIn(linked.checking(), "o1")));
        assertThat(accountBalance(linked.home().owner(), linked.card()))
                .isEqualByComparingTo("75.00");
    }

    @Test
    void aScheduledSyncActsForWhoConnectedTheBankOnlyWhileTheyMayWrite() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "75.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-75.00", "CARD");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        // Undone and forgotten, so the two rows are fresh for the matcher again.
        String id = overview(linked.home().owner()).get("paired").get(0).get("id").asString();
        ok(linked.home().owner().post("/api/bank-pairs/" + id + "/undo", "{}"));
        jdbc.update("DELETE FROM bank_auto_pairs");
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?",
                        UUID.class,
                        linked.card());

        // A connection whose maker can no longer write is suspended before it syncs (rule 4); the
        // matcher holds the same line on its own.
        jdbc.update("UPDATE bank_connections SET created_by = ?", userIdOf(VIEWER_EMAIL));
        pairs.afterSync(household, linked.connection(), null);
        assertThat(groupOf(credit)).as("acting for a viewer pairs nothing").isNull();
        assertThat(count("bank_auto_pairs")).isZero();

        jdbc.update("UPDATE bank_connections SET created_by = ?", userIdOf(OWNER_EMAIL));
        pairs.afterSync(household, linked.connection(), null);
        assertThat(groupOf(credit)).isNotNull();
    }

    // ------------------------------------------------------------------------- access

    /** Every route of {@code /api/bank-pairs}, the one list the authorization sweeps read. */
    static List<BankPairRoutes.Route> everyRoute(UUID pair, UUID row) {
        return BankPairRoutes.everyRoute(pair, row);
    }

    @Test
    void aViewerReadsAndIsRefusedEveryWriteOnBothTransports() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "40.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-40.00", "CARD");
        sync(linked);
        UUID pair = UUID.fromString(onlyPair(linked.home().owner()));
        UUID credit = rowIn(linked.card(), "p1");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        for (BankPairRoutes.Route route : everyRoute(pair, credit)) {
            int expected = route.write() ? 403 : 200;
            assertThat(
                            linked.home()
                                    .viewer()
                                    .send(route.method(), route.path(), route.body())
                                    .status())
                    .as("session %s", route)
                    .isEqualTo(expected);
            assertThat(viewerPhone.send(route.method(), route.path(), route.body()).status())
                    .as("bearer %s", route)
                    .isEqualTo(expected);
        }
        assertThat(anonymous().get("/api/bank-pairs").status()).isEqualTo(401);
        assertThat(groupOf(credit)).as("nothing a viewer sent changed the pair").isNotNull();
        assertThat(count("bank_row_answers")).isZero();
    }

    @Test
    void anotherHouseholdsPairAndRowAreNotFoundOnEitherTransport() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "40.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-40.00", "CARD");
        sync(linked);
        String ours = onlyPair(linked.home().owner());
        Theirs theirs = seedAnotherHouseholdsPair();
        ApiClient bearer = mobile(OWNER_EMAIL, OWNER_SECRET, "Phone");
        try {
            for (ApiClient client : List.of(linked.home().owner(), bearer)) {
                assertThat(client.post("/api/bank-pairs/" + theirs.pair() + "/undo", "{}").status())
                        .isEqualTo(404);
                assertThat(answer(client, theirs.row(), "NONE", null).status()).isEqualTo(404);
                assertThat(answer(client, theirs.row(), "OUTSIDE", null).status()).isEqualTo(404);
                assertThat(
                                client.delete("/api/bank-pairs/rows/" + theirs.row() + "/answer")
                                        .status())
                        .isEqualTo(404);
                assertThat(
                                client.post(
                                                "/api/bank-pairs/dismiss",
                                                "{\"ids\":[\"" + theirs.pair() + "\"]}")
                                        .status())
                        .isEqualTo(204);
                assertThat(client.get("/api/bank-pairs").body())
                        .doesNotContain(theirs.pair().toString());
            }
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT dismissed_at IS NULL AND undone_at IS NULL"
                                            + " FROM bank_auto_pairs WHERE id = ?",
                                    Boolean.class,
                                    theirs.pair()))
                    .as("their pair is untouched")
                    .isTrue();
            assertThat(answer(bearer, rowIn(linked.card(), "p1"), "MAYBE", null).status())
                    .isEqualTo(400);
            assertThat(bearer.post("/api/bank-pairs/" + ours + "/undo", "{}").status())
                    .isEqualTo(204);
        } finally {
            jdbc.update("DELETE FROM households WHERE id = ?", theirs.household());
            jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
            jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
        }
    }

    private record Theirs(UUID household, UUID pair, UUID row) {}

    /**
     * A second household with a matched card payment of its own, in plain SQL: the API and the
     * repositories are what is under test (the AccountCrossHouseholdIT pattern).
     */
    private Theirs seedAnotherHouseholdsPair() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID checking = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID out = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        UUID pair = UUID.randomUUID();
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
                                            + " 'CHECKING', 'GBP', 0), (?, ?, 'Their card',"
                                            + " 'CREDIT_CARD', 'GBP', 0)",
                                    checking,
                                    household,
                                    card,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount, transfer_group_id, external_id) VALUES"
                                            + " (?, ?, ?, CURRENT_DATE, -40, ?, ?),"
                                            + " (?, ?, ?, CURRENT_DATE, 40, ?, ?)",
                                    out,
                                    household,
                                    checking,
                                    group,
                                    "sfin1:" + "3".repeat(64),
                                    in,
                                    household,
                                    card,
                                    group,
                                    "sfin1:" + "4".repeat(64));
                            jdbc.update(
                                    "INSERT INTO bank_auto_pairs (id, household_id,"
                                            + " transfer_group_id, out_transaction_id,"
                                            + " in_transaction_id) VALUES (?, ?, ?, ?, ?)",
                                    pair,
                                    household,
                                    group,
                                    out,
                                    in);
                        });
        return new Theirs(household, pair, in);
    }

    private String onlyPair(ApiClient client) {
        return overview(client).get("paired").get(0).get("id").asString();
    }

    // ------------------------------------------------------------------------- who acts

    @Test
    void aScheduledSyncPairsNothingForARemovedMemberOrADeletedUser() {
        Linked linked = linked();
        bank("c1", "Card").row("p1", daysAgo(3), "75.00", "PAYMENT");
        bank("b1", "Everyday").row("o1", daysAgo(1), "-75.00", "CARD");
        sync(linked);
        UUID credit = rowIn(linked.card(), "p1");
        ok(
                linked.home()
                        .owner()
                        .post(
                                "/api/bank-pairs/" + onlyPair(linked.home().owner()) + "/undo",
                                "{}"));
        jdbc.update("DELETE FROM bank_auto_pairs");
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?",
                        UUID.class,
                        linked.card());
        UUID member = userIdOf(MEMBER_EMAIL);

        // A member who has left the household.
        jdbc.update("UPDATE bank_connections SET created_by = ?", member);
        jdbc.update("DELETE FROM household_members WHERE user_id = ?", member);
        pairs.afterSync(household, linked.connection(), null);
        assertThat(groupOf(credit)).isNull();

        // A user account that no longer exists at all.
        jdbc.update("UPDATE bank_connections SET created_by = ?", UUID.randomUUID());
        pairs.afterSync(household, linked.connection(), null);
        assertThat(groupOf(credit)).isNull();
        assertThat(count("bank_auto_pairs")).isZero();
    }
}
