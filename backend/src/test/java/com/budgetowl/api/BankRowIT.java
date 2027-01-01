package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bankmatch.service.BankMatchTokens;
import com.budgetowl.bankmatch.service.ForeignTokens;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** "Use the bank's row" (rule 30 of docs/features/bank-connections.md), action by action. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "BankSyncService#syncNow",
            "BankSyncWriter#write",
            "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean, String)",
            "PlanLinkService#markBillPaidFromBankRow"
        },
        writers = {
            com.budgetowl.bank.service.BankSyncService.class,
            com.budgetowl.bank.service.BankSyncWriter.class,
            com.budgetowl.income.service.IncomeService.class,
            com.budgetowl.planlink.service.PlanLinkService.class
        })
class BankRowIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    @Autowired private BankMatchTokens tokens;

    @Autowired private PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------------------ candidates

    @Test
    void offers_only_unattached_bank_rows_of_this_account_amount_and_window_closest_first() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");

        UUID near = bankRow(owner, checking, today().minusDays(1), "-120.00");
        UUID far = bankRow(owner, checking, today().minusDays(3), "-120.00");
        bankRow(owner, checking, today().minusDays(4), "-120.00");
        bankRow(owner, checking, today(), "120.00");
        bankRow(owner, checking, today(), "-121.00");
        bankRow(owner, savings, today(), "-120.00");
        createTransaction(owner, checking, today().toString(), "-120.00", null);
        UUID taken = bankRow(owner, checking, today(), "-120.00");
        UUID bill = bill(owner, "Taken", "120.00", null);
        assertThat(
                        owner.put(
                                        occurrence(bill),
                                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}"
                                                .formatted(taken))
                                .status())
                .isEqualTo(200);
        UUID leg = bankRow(owner, checking, today(), "-120.00");
        assertThat(
                        owner.post(
                                        "/api/transactions/" + leg + "/pair",
                                        "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                                .formatted(
                                                        bankRow(owner, savings, today(), "120.00"),
                                                        0,
                                                        0))
                                .status())
                .isEqualTo(200);

        JsonNode found = candidates(owner, checking, "-120.00", today());

        assertThat(ids(found)).containsExactly(near.toString(), far.toString());
        assertThat(found.get(0).get("amount").asString()).isEqualTo("-120.0000");
        assertThat(found.get(0).get("token").asString()).isNotBlank();
    }

    @Test
    void a_viewer_is_refused_and_an_unknown_account_is_not_found() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Checking", "CHECKING");

        assertThat(ask(household.viewer(), checking, "-1.00", today()).status()).isEqualTo(403);
        assertThat(ask(household.member(), UUID.randomUUID(), "-1.00", today()).status())
                .isEqualTo(404);
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "phone");
        assertThat(ask(phone, checking, "-1.00", today()).status()).isEqualTo(200);
        assertThat(ask(household.owner().withoutCsrfToken(), checking, "-1.00", today()).status())
                .isEqualTo(403);
    }

    // ------------------------------------------------------------------------------------ bills

    @Test
    void a_bill_uses_the_banks_row_and_un_paying_detaches_it() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        UUID row = bankRow(owner, checking, today().minusDays(2), "-120.00");
        BigDecimal before = accountBalance(owner, checking);
        Map<String, Object> asSent = stored(row);

        ApiResponse paid =
                payBill(owner, bill, checking, "120.00", token(owner, checking, "-120.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.body()).contains("\"recordedTransaction\":false");
        assertThat(paid.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(paid.stringField("paidDate")).isEqualTo(today().minusDays(2).toString());
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
        assertThat(rows()).isEqualTo(1);

        ApiResponse undone = owner.put(occurrence(bill), "{\"status\":\"DUE\"}");

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(stored(row)).isEqualTo(asSent);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
    }

    @Test
    void a_stale_or_mismatched_token_is_409_and_writes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        UUID row = bankRow(owner, checking, today(), "-120.00");
        String token = token(owner, checking, "-120.00");

        ApiResponse otherAmount = payBill(owner, bill, checking, "119.00", token);
        assertStale(otherAmount);
        jdbc.update("UPDATE transactions SET version = version + 1 WHERE id = ?", row);
        assertStale(payBill(owner, bill, checking, "120.00", token));
        assertStale(payBill(owner, bill, checking, "120.00", "nonsense"));
        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bill_occurrences", Long.class))
                .isZero();
    }

    @Test
    void another_households_token_is_404() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        UUID row = bankRow(owner, checking, today(), "-120.00");

        ApiResponse refused =
                payBill(owner, bill, checking, "120.00", ForeignTokens.issue(tokens, row));

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
    }

    @Test
    void another_households_token_is_404_on_every_action_and_nothing_is_written() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID source = paySource(owner, checking);
        UUID debt = createDebt(owner, "Loan", "1000.00", "5.0", "50.00", null);
        UUID goal = goal(owner, savings);
        UUID row = bankRow(owner, checking, today(), "-50.00");
        String foreign = ForeignTokens.issue(tokens, row);
        long before = rows();

        List<ApiResponse> refused =
                List.of(
                        owner.put(
                                "/api/income/" + source + "/paychecks/" + today(),
                                "{\"receivedAmount\":\"900.00\",\"bankMatchToken\":\"%s\"}"
                                        .formatted(foreign)),
                        logPayment(owner, debt, checking, foreign),
                        payCard(owner, card, checking, "50.00", foreign),
                        owner.post(
                                "/api/card-payments",
                                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"bankMatchTokens\":[\"%s\"],\"cards\":[{\"accountId\":\"%s\",\"amount\":\"50.00\"}]}"
                                        .formatted(checking, today(), foreign, card)),
                        contribute(owner, goal, "50.00", "fromAccountId", checking, foreign));

        assertThat(refused)
                .allSatisfy(
                        response ->
                                assertThat(response.status()).as(response.body()).isEqualTo(404));
        assertThat(rows()).isEqualTo(before);
        for (String table :
                new String[] {"income_receipts", "debt_payments", "card_item_payments"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM goal_contributions WHERE transaction_id"
                                        + " IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void a_changed_bill_or_paycheck_repeat_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        createDebt(owner, "Loan", "1000.00", "5.0", "120.00", bill);
        bankRow(owner, checking, today(), "-120.00");
        String token = token(owner, checking, "-120.00");
        assertThat(payBill(owner, bill, checking, "120.00", token).status()).isEqualTo(200);

        assertStale(
                owner.put(
                        occurrence(bill),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"actualAmount\":\"120.00\",\"bankMatchToken\":\"%s\",\"recordDebtPayment\":true}"
                                .formatted(checking, token)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class)).isZero();

        UUID source = paySource(owner, checking);
        bankRow(owner, checking, today(), "900.00");
        String paycheck = "/api/income/" + source + "/paychecks/" + today();
        String deposit = token(owner, checking, "900.00");
        String body = "{\"receivedAmount\":\"%s\",\"bankMatchToken\":\"%s\"}";
        assertThat(owner.put(paycheck, body.formatted("900.00", deposit)).status()).isEqualTo(200);
        assertStale(owner.put(paycheck, body.formatted("901.00", deposit)));
    }

    @Test
    void a_changed_debt_payment_repeat_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID debt = createDebt(owner, "Loan", "1000.00", "5.0", "50.00", null);
        bankRow(owner, checking, today(), "-50.00");
        String token = token(owner, checking, "-50.00");
        assertThat(logPayment(owner, debt, checking, token).status()).isEqualTo(201);

        ApiResponse noted =
                owner.post(
                        "/api/debts/" + debt + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"paidFromAccountId\":\"%s\",\"bankMatchToken\":\"%s\",\"note\":\"other\"}"
                                .formatted(today(), checking, token));

        assertStale(noted);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(1);
    }

    @Test
    void a_card_repeat_with_other_ticks_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID older =
                createTransaction(owner, card, today().minusDays(9).toString(), "-150.00", null);
        UUID newer =
                createTransaction(owner, card, today().minusDays(8).toString(), "-150.00", null);
        bankRow(owner, checking, today(), "-150.00");
        String token = token(owner, checking, "-150.00");
        String body =
                "{\"fromAccountId\":\"%s\",\"amount\":\"150.00\",\"date\":\"%s\",\"bankMatchTokens\":[\"%s\"],\"itemIds\":[%s]}";
        String path = "/api/accounts/" + card + "/card-payments";
        String ticked = body.formatted(checking, today(), token, "\"" + newer + "\"");
        assertThat(owner.post(path, ticked).status()).isEqualTo(201);

        assertThat(owner.post(path, ticked).status()).isEqualTo(201);
        assertStale(owner.post(path, body.formatted(checking, today(), token, "")));
        assertStale(
                owner.post(path, body.formatted(checking, today(), token, "\"" + older + "\"")));
        assertStale(payCard(owner, card, checking, "140.00", token));
        assertThat(rows()).isEqualTo(4);
    }

    @Test
    void a_card_repeat_judges_older_items_from_the_payments_own_time() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        // The card's side of the payment was synced before either purchase was entered.
        bankRow(owner, card, today(), "150.00");
        createTransaction(owner, card, today().minusDays(9).toString(), "-150.00", null);
        UUID newer =
                createTransaction(owner, card, today().minusDays(8).toString(), "-150.00", null);
        String token = token(owner, card, "150.00");
        String body =
                "{\"fromAccountId\":\"%s\",\"amount\":\"150.00\",\"date\":\"%s\",\"bankMatchTokens\":[\"%s\"],\"itemIds\":[%s]}";
        String path = "/api/accounts/" + card + "/card-payments";
        String ticked = body.formatted(checking, today(), token, "\"" + newer + "\"");
        assertThat(owner.post(path, ticked).status()).isEqualTo(201);

        assertThat(owner.post(path, ticked).status()).isEqualTo(201);
        assertStale(owner.post(path, body.formatted(checking, today(), token, "")));
    }

    @Test
    void a_changed_lump_sum_or_set_aside_repeat_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID one = account(owner, "One", "CREDIT_CARD");
        UUID two = account(owner, "Two", "CREDIT_CARD");
        bankRow(owner, one, today(), "40.00");
        String body =
                "{\"fromAccountId\":\"%s\",\"date\":\"%s\",\"bankMatchTokens\":[\"%s\"],\"note\":%s,\"cards\":[{\"accountId\":\"%s\",\"amount\":\"40.00\"},{\"accountId\":\"%s\",\"amount\":\"%s\"}]}";
        String card = token(owner, one, "40.00");
        String first = body.formatted(checking, today(), card, "null", one, two, "60.00");
        assertThat(owner.post("/api/card-payments", first).status()).isEqualTo(201);
        assertStale(
                owner.post(
                        "/api/card-payments",
                        body.formatted(checking, today(), card, "\"other\"", one, two, "60.00")));
        assertStale(
                owner.post(
                        "/api/card-payments",
                        body.formatted(checking, today(), card, "null", one, two, "61.00")));

        UUID goal = goal(owner, savings);
        bankRow(owner, checking, today(), "-50.00");
        String leaving = token(owner, checking, "-50.00");
        assertThat(contribute(owner, goal, "50.00", "fromAccountId", checking, leaving).status())
                .isEqualTo(201);
        long before = rows();
        assertStale(contribute(owner, goal, "51.00", "fromAccountId", checking, leaving));
        assertStale(
                owner.post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"50.00\",\"date\":\"%s\",\"fromAccountId\":\"%s\",\"note\":\"other\",\"bankMatchTokens\":[\"%s\"]}"
                                .formatted(today(), checking, leaving)));
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void two_bills_racing_for_one_row_give_one_winner() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID power = bill(owner, "Power", "120.00", checking);
        UUID water = bill(owner, "Water", "120.00", checking);
        bankRow(owner, checking, today(), "-120.00");
        String token = token(owner, checking, "-120.00");
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);

        CompletableFuture<ApiResponse> one =
                CompletableFuture.supplyAsync(
                        () -> payBill(owner, power, checking, "120.00", token));
        CompletableFuture<ApiResponse> two =
                CompletableFuture.supplyAsync(
                        () -> payBill(second, water, checking, "120.00", token));

        assertThat(List.of(one.join().status(), two.join().status()))
                .containsExactlyInAnyOrder(200, 409);
    }

    @Test
    void an_old_client_records_its_own_row_beside_the_banks() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        bankRow(owner, checking, today(), "-120.00");

        ApiResponse paid =
                owner.put(
                        occurrence(bill),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));

        assertThat(paid.body()).contains("\"recordedTransaction\":true");
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void a_recorded_payment_the_bank_has_since_claimed_keeps_its_amount_and_date() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        String paidOnce = "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking);
        assertThat(owner.put(occurrence(bill), paidOnce).status()).isEqualTo(200);
        jdbc.update("UPDATE transactions SET external_id = 'sfin1:claimed'");

        ApiResponse changed =
                owner.put(
                        occurrence(bill),
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"actualAmount\":\"99.00\"}"
                                .formatted(checking));

        assertThat(changed.status()).as(changed.body()).isEqualTo(409);
        assertThat(changed.stringField("code")).isEqualTo("bank-row-fixed");
    }

    // -------------------------------------------------------------------------------- paychecks

    @Test
    void a_paycheck_uses_the_banks_deposit_and_undo_leaves_it() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID source = paySource(owner, checking);
        UUID row = bankRow(owner, checking, today().minusDays(1), "900.00");
        BigDecimal before = accountBalance(owner, checking);
        Map<String, Object> asSent = stored(row);
        String paycheck = "/api/income/" + source + "/paychecks/" + today();

        ApiResponse received =
                owner.put(
                        paycheck,
                        "{\"receivedAmount\":\"900.00\",\"requireDeposit\":true,\"bankMatchToken\":\"%s\"}"
                                .formatted(token(owner, checking, "900.00")));

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(received.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(received.body()).contains("\"recordedTransaction\":false");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
        assertThat(rows()).isEqualTo(1);

        assertThat(owner.delete(paycheck).status()).isEqualTo(204);
        assertThat(stored(row)).isEqualTo(asSent);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
    }

    @Test
    void an_old_client_receiving_a_paycheck_records_its_own_deposit() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID source = paySource(owner, checking);
        bankRow(owner, checking, today(), "900.00");

        ApiResponse received =
                owner.put(
                        "/api/income/" + source + "/paychecks/" + today(),
                        "{\"receivedAmount\":\"900.00\",\"recordDeposit\":true}");

        assertThat(received.body()).contains("\"recordedTransaction\":true");
        assertThat(rows()).isEqualTo(2);
    }

    // ----------------------------------------------------------------------------- pay a card

    @Test
    void a_card_payment_attaches_both_bank_legs_and_undo_keeps_them() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID out = filedBankRow(owner, checking, today().minusDays(1), "-150.00");
        UUID in = filedBankRow(owner, card, today().minusDays(2), "150.00");
        BigDecimal checkingBefore = accountBalance(owner, checking);
        BigDecimal cardBefore = accountBalance(owner, card);
        Map<String, Object> outAsSent = stored(out);
        Map<String, Object> inAsSent = stored(in);

        ApiResponse paid =
                payCard(
                        owner,
                        card,
                        checking,
                        "150.00",
                        token(owner, checking, "-150.00"),
                        token(owner, card, "150.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingBefore);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo(cardBefore);

        String transfer = paid.stringField("transferGroupId");
        ApiResponse amended =
                owner.patch("/api/transfers/" + transfer, "{\"version\":2,\"amount\":\"151.00\"}");
        assertThat(amended.status()).as(amended.body()).isEqualTo(409);

        assertThat(owner.delete("/api/transfers/" + transfer).status()).isEqualTo(204);
        assertThat(stored(out)).isEqualTo(outAsSent);
        assertThat(stored(in)).isEqualTo(inAsSent);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void undoing_a_card_payment_that_paid_items_with_the_banks_row_leaves_them_unpaid() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/card-charges",
                                        "{\"kind\":\"INTEREST\",\"amount\":\"25.00\",\"date\":\"%s\"}"
                                                .formatted(today()))
                                .status())
                .isEqualTo(201);
        UUID in = bankRow(owner, card, today(), "25.00");
        ApiResponse paid = payCard(owner, card, checking, "25.00", token(owner, card, "25.00"));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(owner.get("/api/accounts/" + card + "/card").numberField("unpaidCount"))
                .isZero();

        assertThat(owner.delete("/api/transfers/" + paid.stringField("transferGroupId")).status())
                .isEqualTo(204);

        assertThat(owner.get("/api/accounts/" + card + "/card").numberField("unpaidCount"))
                .isEqualTo(1);
        assertThat(stored(in).get("transfer_group_id")).isNull();
    }

    @Test
    void a_card_payment_with_one_side_matched_records_only_the_other() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID out = bankRow(owner, checking, today(), "-150.00");
        BigDecimal checkingBefore = accountBalance(owner, checking);
        Map<String, Object> asSent = stored(out);

        ApiResponse paid =
                payCard(owner, card, checking, "150.00", token(owner, checking, "-150.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingBefore);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("150.0000");

        assertThat(owner.delete("/api/transfers/" + paid.stringField("transferGroupId")).status())
                .isEqualTo(204);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(out)).isEqualTo(asSent);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("0.0000");
    }

    @Test
    void a_lump_sum_gives_each_card_its_own_bank_row_and_an_unused_token_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID one = account(owner, "One", "CREDIT_CARD");
        UUID two = account(owner, "Two", "CREDIT_CARD");
        bankRow(owner, one, today(), "40.00");
        bankRow(owner, two, today(), "60.00");
        String first = token(owner, one, "40.00");
        String second = token(owner, two, "60.00");
        String body =
                """
                {"fromAccountId":"%s","date":"%s","bankMatchTokens":["%s","%s"],
                 "cards":[{"accountId":"%s","amount":"40.00"},{"accountId":"%s","amount":"%s"}]}
                """;

        assertStale(
                owner.post(
                        "/api/card-payments",
                        body.formatted(checking, today(), first, second, one, two, "61.00")));
        assertThat(rows()).isEqualTo(2);

        ApiResponse paid =
                owner.post(
                        "/api/card-payments",
                        body.formatted(checking, today(), first, second, one, two, "60.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(4);
        assertThat(accountBalance(owner, one)).isEqualByComparingTo("40.0000");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("-100.0000");
    }

    @Test
    void an_old_client_paying_a_card_records_both_legs() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        bankRow(owner, checking, today(), "-150.00");

        ApiResponse paid = payCard(owner, card, checking, "150.00");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(3);
    }

    // ------------------------------------------------------------------------------------ goals

    @Test
    void a_set_aside_records_only_the_unmatched_leg_and_removal_keeps_the_banks() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID goal = goal(owner, savings);
        UUID out = filedBankRow(owner, checking, today(), "-50.00");
        BigDecimal before = accountBalance(owner, checking);
        Map<String, Object> asSent = stored(out);

        ApiResponse saved =
                contribute(
                        owner,
                        goal,
                        "50.00",
                        "fromAccountId",
                        checking,
                        token(owner, checking, "-50.00"));

        assertThat(saved.status()).as(saved.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo("50.0000");

        assertThat(
                        owner.delete(
                                        "/api/goals/%s/contributions/%s"
                                                .formatted(goal, saved.stringField("id")))
                                .status())
                .isEqualTo(204);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(out)).isEqualTo(asSent);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo("0.0000");
    }

    @Test
    void a_withdrawal_with_both_legs_at_the_bank_records_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID goal = goal(owner, savings);
        bankRow(owner, savings, today(), "-30.00");
        bankRow(owner, checking, today(), "30.00");
        BigDecimal savingsBefore = accountBalance(owner, savings);
        BigDecimal checkingBefore = accountBalance(owner, checking);

        ApiResponse taken =
                contribute(
                        owner,
                        goal,
                        "-30.00",
                        "intoAccountId",
                        checking,
                        token(owner, savings, "-30.00"),
                        token(owner, checking, "30.00"));

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(savingsBefore);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingBefore);
    }

    @Test
    void a_withdrawal_from_a_goal_kept_nowhere_links_the_banks_deposit() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID goal = goal(owner, null);
        UUID row = bankRow(owner, checking, today(), "30.00");
        BigDecimal before = accountBalance(owner, checking);

        ApiResponse taken =
                contribute(
                        owner,
                        goal,
                        "-30.00",
                        "intoAccountId",
                        checking,
                        token(owner, checking, "30.00"));

        assertThat(taken.status()).as(taken.body()).isEqualTo(201);
        assertThat(taken.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);
        assertThat(
                        owner.delete(
                                        "/api/goals/%s/contributions/%s"
                                                .formatted(goal, taken.stringField("id")))
                                .status())
                .isEqualTo(204);
        assertThat(rows()).isEqualTo(1);
    }

    // ---------------------------------------------------------------------------- debt payments

    @Test
    void a_debt_payment_uses_the_banks_row_and_deleting_it_leaves_the_row() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID debt = createDebt(owner, "Loan", "1000.00", "5.0", "50.00", null);
        UUID row = bankRow(owner, checking, today().minusDays(1), "-50.00");
        BigDecimal before = accountBalance(owner, checking);
        Map<String, Object> asSent = stored(row);

        ApiResponse logged = logPayment(owner, debt, checking, token(owner, checking, "-50.00"));

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(logged.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(logged.stringField("paidDate")).isEqualTo(today().minusDays(1).toString());
        assertThat(rows()).isEqualTo(1);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(before);

        assertThat(
                        owner.delete(
                                        "/api/debts/%s/payments/%s"
                                                .formatted(debt, logged.stringField("id")))
                                .status())
                .isEqualTo(204);
        assertThat(stored(row)).isEqualTo(asSent);
    }

    @Test
    void a_debt_payment_cannot_take_a_row_a_bill_holds() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID debt = createDebt(owner, "Loan", "1000.00", "5.0", "50.00", null);
        UUID bill = bill(owner, "Power", "50.00", checking);
        bankRow(owner, checking, today(), "-50.00");
        String token = token(owner, checking, "-50.00");
        assertThat(payBill(owner, bill, checking, "50.00", token).status()).isEqualTo(200);

        assertStale(logPayment(owner, debt, checking, token));
        assertThat(candidates(owner, checking, "-50.00", today())).isEmpty();
    }

    // ------------------------------------------------------------------------- hand-paired rows

    @Test
    void a_hand_paired_bank_pair_is_filed_as_before_after_a_split_or_a_delete() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID out = filedBankRow(owner, checking, today(), "-75.00");
        UUID in = filedBankRow(owner, savings, today(), "75.00");
        Map<String, Object> outAsSent = stored(out);
        Map<String, Object> inAsSent = stored(in);

        String split = pair(owner, out, in);
        assertThat(stored(out).get("payee_id")).isNull();
        assertThat(stored(out).get("category_id")).isNull();
        ApiResponse parted =
                owner.post(
                        "/api/transfers/" + split + "/split",
                        "{\"version\":%d}"
                                .formatted(
                                        owner.get("/api/transfers/" + split)
                                                .numberField("version")));
        assertThat(parted.status()).as(parted.body()).isEqualTo(200);
        assertThat(stored(out)).isEqualTo(outAsSent);
        assertThat(stored(in)).isEqualTo(inAsSent);

        String deleted = pair(owner, out, in);
        assertThat(owner.delete("/api/transfers/" + deleted).status()).isEqualTo(204);
        assertThat(stored(out)).isEqualTo(outAsSent);
        assertThat(stored(in)).isEqualTo(inAsSent);
        assertThat(rows()).isEqualTo(2);
    }

    // ------------------------------------------------------------------------- what is excluded

    @Test
    void a_row_an_envelope_a_goal_or_a_paycheck_holds_is_not_offered() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID envelope =
                created(
                        owner.post(
                                "/api/envelopes",
                                "{\"name\":\"Food\",\"period\":\"%s\",\"amount\":\"400.00\"}"
                                        .formatted(month())));
        UUID inEnvelope =
                created(
                        owner.post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-10.00\",\"envelopeId\":\"%s\"}"
                                        .formatted(checking, today(), envelope)));
        jdbc.update("UPDATE transactions SET external_id = 'sfin1:env' WHERE id = ?", inEnvelope);
        assertThat(candidates(owner, checking, "-10.00", today())).isEmpty();

        // Money in: from 0.12.0 a goal links only money into its account, never a purchase
        // (ADR-0093, D9), so the row a goal holds is a deposit.
        UUID forGoal = bankRow(owner, checking, today(), "20.00");
        assertThat(candidates(owner, checking, "20.00", today())).hasSize(1);
        ApiResponse linked =
                owner.post(
                        "/api/goals/" + goal(owner, null) + "/contributions",
                        "{\"amount\":\"20.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                .formatted(today(), forGoal));
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        assertThat(candidates(owner, checking, "20.00", today())).isEmpty();

        UUID forPay = bankRow(owner, checking, today(), "900.00");
        UUID source = paySource(owner, checking);
        assertThat(candidates(owner, checking, "900.00", today())).hasSize(1);
        ApiResponse received =
                owner.put(
                        "/api/income/" + source + "/paychecks/" + today(),
                        "{\"transactionId\":\"%s\"}".formatted(forPay));
        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(candidates(owner, checking, "900.00", today())).isEmpty();
    }

    // --------------------------------------------------------------- stale and racing, two legs

    @Test
    void a_stale_token_on_a_card_payment_or_a_goal_is_409_and_writes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID goal = goal(owner, savings);
        UUID row = bankRow(owner, checking, today(), "-50.00");
        String token = token(owner, checking, "-50.00");
        jdbc.update("UPDATE transactions SET version = version + 1 WHERE id = ?", row);

        assertStale(payCard(owner, card, checking, "50.00", token));
        assertStale(contribute(owner, goal, "50.00", "fromAccountId", checking, token));
        assertThat(rows()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goal_contributions", Long.class))
                .isZero();
    }

    @Test
    void two_card_payments_racing_for_one_bank_row_give_one_winner() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        UUID other = account(owner, "Other", "CREDIT_CARD");
        bankRow(owner, checking, today(), "-150.00");
        String token = token(owner, checking, "-150.00");
        ApiClient second = signIn(MEMBER_EMAIL, MEMBER_SECRET);

        CompletableFuture<ApiResponse> one =
                CompletableFuture.supplyAsync(
                        () -> payCard(owner, card, checking, "150.00", token));
        CompletableFuture<ApiResponse> two =
                CompletableFuture.supplyAsync(
                        () -> payCard(second, other, checking, "150.00", token));

        assertThat(List.of(one.join().status(), two.join().status()))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(rows()).isEqualTo(2);
    }

    // ---------------------------------------------------------------------- a repeated request

    @Test
    void repeating_mark_paid_or_received_answers_as_before() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        bankRow(owner, checking, today(), "-120.00");
        String billToken = token(owner, checking, "-120.00");
        assertThat(payBill(owner, bill, checking, "120.00", billToken).status()).isEqualTo(200);

        ApiResponse again = payBill(owner, bill, checking, "120.00", billToken);

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertStale(payBill(owner, bill, checking, "119.00", billToken));

        UUID source = paySource(owner, checking);
        bankRow(owner, checking, today(), "900.00");
        String paycheck = "/api/income/" + source + "/paychecks/" + today();
        String body =
                "{\"receivedAmount\":\"900.00\",\"bankMatchToken\":\"%s\"}"
                        .formatted(token(owner, checking, "900.00"));
        assertThat(owner.put(paycheck, body).status()).isEqualTo(200);

        ApiResponse received = owner.put(paycheck, body);

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void repeating_a_debt_payment_answers_with_the_one_logged() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID debt = createDebt(owner, "Loan", "1000.00", "5.0", "50.00", null);
        bankRow(owner, checking, today(), "-50.00");
        String token = token(owner, checking, "-50.00");
        ApiResponse first = logPayment(owner, debt, checking, token);
        assertThat(first.status()).as(first.body()).isEqualTo(201);

        ApiResponse again = logPayment(owner, debt, checking, token);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("id")).isEqualTo(first.stringField("id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(1);
    }

    @Test
    void repeating_a_card_payment_answers_with_the_one_made() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        bankRow(owner, checking, today(), "-150.00");
        String token = token(owner, checking, "-150.00");
        ApiResponse first = payCard(owner, card, checking, "150.00", token);
        assertThat(first.status()).as(first.body()).isEqualTo(201);

        ApiResponse again = payCard(owner, card, checking, "150.00", token);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("transferGroupId"))
                .isEqualTo(first.stringField("transferGroupId"));
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void repeating_a_lump_sum_answers_with_the_one_made() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID one = account(owner, "One", "CREDIT_CARD");
        UUID two = account(owner, "Two", "CREDIT_CARD");
        bankRow(owner, one, today(), "40.00");
        String body =
                """
                {"fromAccountId":"%s","date":"%s","bankMatchTokens":["%s"],
                 "cards":[{"accountId":"%s","amount":"40.00"},{"accountId":"%s","amount":"60.00"}]}
                """
                        .formatted(checking, today(), token(owner, one, "40.00"), one, two);
        ApiResponse first = owner.post("/api/card-payments", body);
        assertThat(first.status()).as(first.body()).isEqualTo(201);

        ApiResponse again = owner.post("/api/card-payments", body);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("groupId")).isEqualTo(first.stringField("groupId"));
        assertThat(rows()).isEqualTo(4);
    }

    @Test
    void repeating_a_set_aside_answers_with_the_one_recorded() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID goal = goal(owner, savings);
        bankRow(owner, checking, today(), "-50.00");
        String token = token(owner, checking, "-50.00");
        ApiResponse first = contribute(owner, goal, "50.00", "fromAccountId", checking, token);
        assertThat(first.status()).as(first.body()).isEqualTo(201);

        ApiResponse again = contribute(owner, goal, "50.00", "fromAccountId", checking, token);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        assertThat(again.stringField("id")).isEqualTo(first.stringField("id"));
        assertThat(rows()).isEqualTo(2);
    }

    // ----------------------------------------------------------------- asset rows, other homes

    @Test
    void a_row_a_metal_entry_or_an_asset_sale_holds_is_never_offered() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID gold =
                created(
                        owner.post(
                                "/api/assets",
                                """
                                {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL",
                                 "metal":"GOLD","quantity":"10","unit":"TROY_OUNCE",
                                 "purity":"0.9999","value":"1000","valueAsOf":"%s",
                                 "currency":"GBP"}
                                """
                                        .formatted(today())));
        created(
                owner.post(
                        "/api/assets/" + gold + "/metal-entries",
                        "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"2\",\"amount\":\"250.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(today(), checking)));
        assertThat(
                        owner.post(
                                        "/api/assets/" + gold + "/sale",
                                        "{\"date\":\"%s\",\"quantity\":\"1\",\"amount\":\"130.00\",\"intoAccountId\":\"%s\"}"
                                                .formatted(today(), checking))
                                .status())
                .isEqualTo(200);
        UUID home =
                created(
                        owner.post(
                                "/api/assets",
                                """
                                {"name":"Home","kind":"PROPERTY","valuation":"MANUAL",
                                 "value":"400000.00","valueAsOf":"%s","currency":"GBP"}
                                """
                                        .formatted(today())));
        assertThat(
                        owner.post(
                                        "/api/assets/" + home + "/sale",
                                        "{\"date\":\"%s\",\"amount\":\"5000.00\",\"intoAccountId\":\"%s\"}"
                                                .formatted(today(), checking))
                                .status())
                .isEqualTo(200);
        jdbc.update("UPDATE transactions SET external_id = 'sfin1:' || id");
        assertThat(rows()).isEqualTo(3);

        for (String amount : List.of("-250.00", "130.00", "5000.00")) {
            assertThat(candidates(owner, checking, amount, today())).as(amount).isEmpty();
        }
    }

    @Test
    void another_households_account_is_not_found() {
        Household household = seedHousehold();
        UUID theirs = UUID.randomUUID();
        UUID home = UUID.randomUUID();
        UUID them = UUID.randomUUID();
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        try {
            // In one transaction: a household may not be left without an owner at commit.
            new TransactionTemplate(transactionManager)
                    .executeWithoutResult(
                            status -> {
                                jdbc.update(
                                        "INSERT INTO users (id, email, display_name) VALUES (?, 'their-owner@example.com', 'Them')",
                                        them);
                                jdbc.update(
                                        "INSERT INTO households (id, name, base_currency) VALUES (?, 'Theirs', 'GBP')",
                                        home);
                                jdbc.update(
                                        "INSERT INTO household_members (id, household_id, user_id, role) VALUES (?, ?, ?, 'OWNER')",
                                        UUID.randomUUID(),
                                        home,
                                        them);
                                jdbc.update(
                                        "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance) VALUES (?, ?, 'Theirs', 'CHECKING', 'GBP', 0)",
                                        theirs,
                                        home);
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id, date, amount, external_id) VALUES (?, ?, ?, CURRENT_DATE, -9.0000, 'sfin1:theirs')",
                                        UUID.randomUUID(),
                                        home,
                                        theirs);
                            });

            ApiResponse refused = ask(household.owner(), theirs, "-9.00", today());

            assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        } finally {
            jdbc.update("DELETE FROM households WHERE id = ?", home);
            jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
        }
    }

    // ------------------------------------------------------------------------------- internals

    private UUID account(ApiClient client, String name, String type) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"0.0000"}
                        """
                                .formatted(name, type));
        return created(response);
    }

    private static UUID created(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    /** A row as the sync writes it: an ordinary row carrying the bank's identity. */
    private UUID bankRow(ApiClient client, UUID account, LocalDate date, String amount) {
        UUID id = createTransaction(client, account, date.toString(), amount, null);
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + id, id);
        return id;
    }

    /** A bank row as the household has since filed it: a payee and a category. */
    private UUID filedBankRow(ApiClient client, UUID account, LocalDate date, String amount) {
        ApiResponse response =
                client.post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"%s\",\"payeeName\":\"Acme %s\",\"categoryId\":\"%s\"}"
                                .formatted(
                                        account,
                                        date,
                                        amount,
                                        amount,
                                        jdbc.queryForObject(
                                                "SELECT id FROM categories ORDER BY name LIMIT 1",
                                                UUID.class)));
        UUID id = created(response);
        jdbc.update("UPDATE transactions SET external_id = ? WHERE id = ?", "sfin1:" + id, id);
        assertThat(stored(id).get("payee_id")).isNotNull();
        assertThat(stored(id).get("category_id")).isNotNull();
        return id;
    }

    private Map<String, Object> stored(UUID id) {
        return jdbc.queryForMap(
                "SELECT account_id, date, amount, external_id, transfer_group_id, payee_id,"
                        + " category_id, note FROM transactions WHERE id = ?",
                id);
    }

    private static String pair(ApiClient client, UUID one, UUID other) {
        ApiResponse paired =
                client.post(
                        "/api/transactions/" + one + "/pair",
                        "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                .formatted(other, version(client, one), version(client, other)));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        return paired.stringField("id");
    }

    private static long version(ApiClient client, UUID transaction) {
        return client.get("/api/transactions/" + transaction).numberField("version");
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);
    }

    private static ApiResponse ask(ApiClient client, UUID account, String amount, LocalDate date) {
        return client.post(
                "/api/bank-candidates",
                "{\"legs\":[{\"accountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"}]}"
                        .formatted(account, amount, date));
    }

    private static JsonNode candidates(
            ApiClient client, UUID account, String amount, LocalDate date) {
        ApiResponse response = ask(client, account, amount, date);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body()).get("legs").get(0).get("candidates");
    }

    private static List<String> ids(JsonNode candidates) {
        List<String> ids = new ArrayList<>();
        candidates.forEach(one -> ids.add(one.get("transactionId").asString()));
        return ids;
    }

    private static String token(ApiClient client, UUID account, String amount) {
        return candidates(client, account, amount, today()).get(0).get("token").asString();
    }

    private static void assertStale(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(409);
        assertThat(response.stringField("code")).isEqualTo("bank-match-stale");
    }

    private UUID bill(ApiClient client, String name, String amount, UUID paidFrom) {
        return created(
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}%s}
                        """
                                .formatted(
                                        name,
                                        amount,
                                        today().getDayOfMonth(),
                                        paidFrom == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + paidFrom + "\"")));
    }

    private static String occurrence(UUID bill) {
        return "/api/bills/" + bill + "/occurrences/" + today();
    }

    private static ApiResponse payBill(
            ApiClient client, UUID bill, UUID account, String amount, String token) {
        return client.put(
                occurrence(bill),
                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"actualAmount\":\"%s\",\"bankMatchToken\":\"%s\"}"
                        .formatted(account, amount, token));
    }

    private UUID paySource(ApiClient client, UUID account) {
        return created(
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"900.00","accountId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(account, today().getDayOfMonth())));
    }

    private static ApiResponse payCard(
            ApiClient client, UUID card, UUID from, String amount, String... tokens) {
        String matches =
                tokens.length == 0
                        ? ""
                        : ",\"bankMatchTokens\":[\"" + String.join("\",\"", tokens) + "\"]";
        return client.post(
                "/api/accounts/" + card + "/card-payments",
                "{\"fromAccountId\":\"%s\",\"amount\":\"%s\",\"date\":\"%s\"%s}"
                        .formatted(from, amount, today(), matches));
    }

    private UUID goal(ApiClient client, UUID account) {
        UUID id =
                created(
                        client.post(
                                "/api/goals",
                                account == null
                                        ? "{\"name\":\"Trip\",\"targetAmount\":\"600\",\"startingAmount\":\"100\"}"
                                        : "{\"name\":\"Trip\",\"targetAmount\":\"600\",\"startingAmount\":\"100\",\"accountId\":\"%s\"}"
                                                .formatted(account)));
        return id;
    }

    private static ApiResponse contribute(
            ApiClient client,
            UUID goal,
            String amount,
            String field,
            UUID account,
            String... tokens) {
        return client.post(
                "/api/goals/" + goal + "/contributions",
                "{\"amount\":\"%s\",\"date\":\"%s\",\"%s\":\"%s\",\"bankMatchTokens\":[\"%s\"]}"
                        .formatted(amount, today(), field, account, String.join("\",\"", tokens)));
    }

    private static ApiResponse logPayment(ApiClient client, UUID debt, UUID account, String token) {
        return client.post(
                "/api/debts/" + debt + "/payments",
                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"paidFromAccountId\":\"%s\",\"bankMatchToken\":\"%s\"}"
                        .formatted(today(), account, token));
    }
}
