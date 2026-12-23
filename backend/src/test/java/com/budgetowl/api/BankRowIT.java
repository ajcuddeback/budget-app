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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** "Use the bank's row" (rule 30 of docs/features/bank-connections.md), action by action. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankRowIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final YearMonth MONTH = YearMonth.from(TODAY);

    @Autowired private BankMatchTokens tokens;

    // ------------------------------------------------------------------------------ candidates

    @Test
    void offers_only_unattached_bank_rows_of_this_account_amount_and_window_closest_first() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");

        UUID near = bankRow(owner, checking, TODAY.minusDays(1), "-120.00");
        UUID far = bankRow(owner, checking, TODAY.minusDays(3), "-120.00");
        bankRow(owner, checking, TODAY.minusDays(4), "-120.00");
        bankRow(owner, checking, TODAY, "120.00");
        bankRow(owner, checking, TODAY, "-121.00");
        bankRow(owner, savings, TODAY, "-120.00");
        createTransaction(owner, checking, TODAY.toString(), "-120.00", null);
        UUID taken = bankRow(owner, checking, TODAY, "-120.00");
        UUID bill = bill(owner, "Taken", "120.00", null);
        assertThat(
                        owner.put(
                                        occurrence(bill),
                                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"}"
                                                .formatted(taken))
                                .status())
                .isEqualTo(200);
        UUID leg = bankRow(owner, checking, TODAY, "-120.00");
        assertThat(
                        owner.post(
                                        "/api/transactions/" + leg + "/pair",
                                        "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                                .formatted(
                                                        bankRow(owner, savings, TODAY, "120.00"),
                                                        0,
                                                        0))
                                .status())
                .isEqualTo(200);

        JsonNode found = candidates(owner, checking, "-120.00", TODAY);

        assertThat(ids(found)).containsExactly(near.toString(), far.toString());
        assertThat(found.get(0).get("amount").asString()).isEqualTo("-120.0000");
        assertThat(found.get(0).get("token").asString()).isNotBlank();
    }

    @Test
    void a_viewer_is_refused_and_an_unknown_account_is_not_found() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Checking", "CHECKING");

        assertThat(ask(household.viewer(), checking, "-1.00", TODAY).status()).isEqualTo(403);
        assertThat(ask(household.member(), UUID.randomUUID(), "-1.00", TODAY).status())
                .isEqualTo(404);
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "phone");
        assertThat(ask(phone, checking, "-1.00", TODAY).status()).isEqualTo(200);
        assertThat(ask(household.owner().withoutCsrfToken(), checking, "-1.00", TODAY).status())
                .isEqualTo(403);
    }

    // ------------------------------------------------------------------------------------ bills

    @Test
    void a_bill_uses_the_banks_row_and_un_paying_detaches_it() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        UUID row = bankRow(owner, checking, TODAY.minusDays(2), "-120.00");
        String before = balance(owner, checking);
        Map<String, Object> asSent = stored(row);

        ApiResponse paid =
                payBill(owner, bill, checking, "120.00", token(owner, checking, "-120.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.body()).contains("\"recordedTransaction\":false");
        assertThat(paid.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(paid.stringField("paidDate")).isEqualTo(TODAY.minusDays(2).toString());
        assertThat(balance(owner, checking)).isEqualTo(before);
        assertThat(rows()).isEqualTo(1);

        ApiResponse undone = owner.put(occurrence(bill), "{\"status\":\"DUE\"}");

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(stored(row)).isEqualTo(asSent);
        assertThat(balance(owner, checking)).isEqualTo(before);
    }

    @Test
    void a_stale_or_mismatched_token_is_409_and_writes_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID bill = bill(owner, "Power", "120.00", checking);
        UUID row = bankRow(owner, checking, TODAY, "-120.00");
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
        UUID row = bankRow(owner, checking, TODAY, "-120.00");

        ApiResponse refused =
                payBill(owner, bill, checking, "120.00", ForeignTokens.issue(tokens, row));

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
    }

    @Test
    void two_bills_racing_for_one_row_give_one_winner() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID power = bill(owner, "Power", "120.00", checking);
        UUID water = bill(owner, "Water", "120.00", checking);
        bankRow(owner, checking, TODAY, "-120.00");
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
        bankRow(owner, checking, TODAY, "-120.00");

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
        UUID row = bankRow(owner, checking, TODAY.minusDays(1), "900.00");
        String before = balance(owner, checking);
        Map<String, Object> asSent = stored(row);
        String paycheck = "/api/income/" + source + "/paychecks/" + TODAY;

        ApiResponse received =
                owner.put(
                        paycheck,
                        "{\"receivedAmount\":\"900.00\",\"requireDeposit\":true,\"bankMatchToken\":\"%s\"}"
                                .formatted(token(owner, checking, "900.00")));

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(received.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(received.body()).contains("\"recordedTransaction\":false");
        assertThat(balance(owner, checking)).isEqualTo(before);
        assertThat(rows()).isEqualTo(1);

        assertThat(owner.delete(paycheck).status()).isEqualTo(204);
        assertThat(stored(row)).isEqualTo(asSent);
        assertThat(balance(owner, checking)).isEqualTo(before);
    }

    @Test
    void an_old_client_receiving_a_paycheck_records_its_own_deposit() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID source = paySource(owner, checking);
        bankRow(owner, checking, TODAY, "900.00");

        ApiResponse received =
                owner.put(
                        "/api/income/" + source + "/paychecks/" + TODAY,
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
        UUID out = bankRow(owner, checking, TODAY.minusDays(1), "-150.00");
        UUID in = bankRow(owner, card, TODAY.minusDays(2), "150.00");
        String checkingBefore = balance(owner, checking);
        String cardBefore = balance(owner, card);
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
        assertThat(balance(owner, checking)).isEqualTo(checkingBefore);
        assertThat(balance(owner, card)).isEqualTo(cardBefore);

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
                                                .formatted(TODAY))
                                .status())
                .isEqualTo(201);
        UUID in = bankRow(owner, card, TODAY, "25.00");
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
        UUID out = bankRow(owner, checking, TODAY, "-150.00");
        String checkingBefore = balance(owner, checking);
        Map<String, Object> asSent = stored(out);

        ApiResponse paid =
                payCard(owner, card, checking, "150.00", token(owner, checking, "-150.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(2);
        assertThat(balance(owner, checking)).isEqualTo(checkingBefore);
        assertThat(balance(owner, card)).isEqualTo("150.0000");

        assertThat(owner.delete("/api/transfers/" + paid.stringField("transferGroupId")).status())
                .isEqualTo(204);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(out)).isEqualTo(asSent);
        assertThat(balance(owner, card)).isEqualTo("0.0000");
    }

    @Test
    void a_lump_sum_gives_each_card_its_own_bank_row_and_an_unused_token_is_stale() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID one = account(owner, "One", "CREDIT_CARD");
        UUID two = account(owner, "Two", "CREDIT_CARD");
        bankRow(owner, one, TODAY, "40.00");
        bankRow(owner, two, TODAY, "60.00");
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
                        body.formatted(checking, TODAY, first, second, one, two, "61.00")));
        assertThat(rows()).isEqualTo(2);

        ApiResponse paid =
                owner.post(
                        "/api/card-payments",
                        body.formatted(checking, TODAY, first, second, one, two, "60.00"));

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(rows()).isEqualTo(4);
        assertThat(balance(owner, one)).isEqualTo("40.0000");
        assertThat(balance(owner, checking)).isEqualTo("-100.0000");
    }

    @Test
    void an_old_client_paying_a_card_records_both_legs() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID card = account(owner, "Card", "CREDIT_CARD");
        bankRow(owner, checking, TODAY, "-150.00");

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
        UUID out = bankRow(owner, checking, TODAY, "-50.00");
        String before = balance(owner, checking);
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
        assertThat(balance(owner, checking)).isEqualTo(before);
        assertThat(balance(owner, savings)).isEqualTo("50.0000");

        assertThat(
                        owner.delete(
                                        "/api/goals/%s/contributions/%s"
                                                .formatted(goal, saved.stringField("id")))
                                .status())
                .isEqualTo(204);
        assertThat(rows()).isEqualTo(1);
        assertThat(stored(out)).isEqualTo(asSent);
        assertThat(balance(owner, savings)).isEqualTo("0.0000");
    }

    @Test
    void a_withdrawal_with_both_legs_at_the_bank_records_nothing() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID savings = account(owner, "Savings", "SAVINGS");
        UUID goal = goal(owner, savings);
        bankRow(owner, savings, TODAY, "-30.00");
        bankRow(owner, checking, TODAY, "30.00");
        String savingsBefore = balance(owner, savings);
        String checkingBefore = balance(owner, checking);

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
        assertThat(balance(owner, savings)).isEqualTo(savingsBefore);
        assertThat(balance(owner, checking)).isEqualTo(checkingBefore);
    }

    @Test
    void a_withdrawal_from_a_goal_kept_nowhere_links_the_banks_deposit() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = account(owner, "Checking", "CHECKING");
        UUID goal = goal(owner, null);
        UUID row = bankRow(owner, checking, TODAY, "30.00");
        String before = balance(owner, checking);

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
        assertThat(balance(owner, checking)).isEqualTo(before);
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
        UUID row = bankRow(owner, checking, TODAY.minusDays(1), "-50.00");
        String before = balance(owner, checking);
        Map<String, Object> asSent = stored(row);

        ApiResponse logged = logPayment(owner, debt, checking, token(owner, checking, "-50.00"));

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(logged.stringField("transactionId")).isEqualTo(row.toString());
        assertThat(logged.stringField("paidDate")).isEqualTo(TODAY.minusDays(1).toString());
        assertThat(rows()).isEqualTo(1);
        assertThat(balance(owner, checking)).isEqualTo(before);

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
        bankRow(owner, checking, TODAY, "-50.00");
        String token = token(owner, checking, "-50.00");
        assertThat(payBill(owner, bill, checking, "50.00", token).status()).isEqualTo(200);

        assertStale(logPayment(owner, debt, checking, token));
        assertThat(candidates(owner, checking, "-50.00", TODAY)).isEmpty();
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

    private Map<String, Object> stored(UUID id) {
        return jdbc.queryForMap(
                "SELECT account_id, date, amount, external_id, transfer_group_id"
                        + " FROM transactions WHERE id = ?",
                id);
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);
    }

    private static String balance(ApiClient client, UUID account) {
        String text = client.get("/api/accounts/" + account).stringField("balance");
        return new BigDecimal(text).setScale(4).toPlainString();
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
        return candidates(client, account, amount, TODAY).get(0).get("token").asString();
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
                                        TODAY.getDayOfMonth(),
                                        paidFrom == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + paidFrom + "\"")));
    }

    private static String occurrence(UUID bill) {
        return "/api/bills/" + bill + "/occurrences/" + TODAY;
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
                                .formatted(account, TODAY.getDayOfMonth())));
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
                        .formatted(from, amount, TODAY, matches));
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
                        .formatted(amount, TODAY, field, account, String.join("\",\"", tokens)));
    }

    private static ApiResponse logPayment(ApiClient client, UUID debt, UUID account, String token) {
        return client.post(
                "/api/debts/" + debt + "/payments",
                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"paidFromAccountId\":\"%s\",\"bankMatchToken\":\"%s\"}"
                        .formatted(TODAY, account, token));
    }
}
