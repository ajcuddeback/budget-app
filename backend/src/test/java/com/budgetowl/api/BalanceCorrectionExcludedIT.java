package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.checkin.persistence.CheckInLedgerRepository;
import com.budgetowl.imports.persistence.ImportLedgerRepository;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A balance correction counts in the balance and in net worth history and nowhere else (#133,
 * docs/features/accounts.md, "Where the marker matters"): one assertion per aggregate that means
 * real income, spending or an unowned row, and one per plan item it can never be attached to.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BalanceCorrectionExcludedIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static String month() {
        return YearMonth.from(today()).toString();
    }

    private static final LocalDate FROM = LocalDate.of(2000, 1, 1);
    private static final LocalDate TO = LocalDate.of(2999, 12, 31);

    @Autowired private CheckInLedgerRepository checkInLedger;
    @Autowired private ImportLedgerRepository importLedger;
    @Autowired private TransactionRepository transactions;

    /** Records a correction and returns its transaction id. */
    private UUID correct(ApiClient client, UUID account, String stated) {
        ApiResponse response =
                client.post(
                        "/api/accounts/" + account + "/balance-corrections",
                        "{\"statedBalance\":\"" + stated + "\"}");
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(
                JSON.readTree(response.body()).get("transaction").get("id").asString());
    }

    private UUID householdId() {
        return jdbc.queryForObject("SELECT id FROM households", UUID.class);
    }

    private static JsonNode read(ApiResponse response) {
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    // ------------------------------------------------------------------------------ Insights

    @Test
    void insights_totals_kept_and_the_uncategorised_count_do_not_move() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(
                household.owner(),
                account,
                today().toString(),
                "-10",
                seededCategoryId("Groceries"));
        createTransaction(household.owner(), account, today().toString(), "-5", null);
        String income = "/api/reports/income-and-spending?from=" + month() + "&to=" + month();
        String spending = "/api/reports/spending-by-category?from=" + month() + "&to=" + month();
        JsonNode incomeBefore = read(household.owner().get(income));
        JsonNode spendingBefore = read(household.owner().get(spending));

        correct(household.owner(), account, "-500");
        UUID other = createAccount(household.owner(), "Other", null);
        correct(household.owner(), other, "900");

        assertThat(read(household.owner().get(income))).isEqualTo(incomeBefore);
        assertThat(read(household.owner().get(spending))).isEqualTo(spendingBefore);
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("-500.0000");
    }

    // ------------------------------------------------------------------------------- Ledger

    @Test
    void the_ledger_lists_it_but_never_as_needing_a_category() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, today().toString(), "-5", null);
        correct(household.owner(), account, "-400");

        JsonNode needs = read(household.owner().get("/api/transactions?uncategorised=true"));
        JsonNode all = read(household.owner().get("/api/transactions"));

        assertThat(needs.get("totalElements").asLong()).isEqualTo(1);
        assertThat(all.get("totalElements").asLong()).isEqualTo(2);
    }

    @Test
    void a_new_row_with_the_same_amount_and_date_is_not_a_likely_duplicate_of_it() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        correct(household.owner(), account, "40"); // -60 today

        JsonNode check =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/transactions/duplicates?accountId="
                                                + account
                                                + "&amount=-60&date="
                                                + today()));

        assertThat(check.get("duplicates")).isEmpty();
    }

    // ------------------------------------------------------------------- What's left / period

    @Test
    void whats_left_and_the_unplanned_spending_do_not_move() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, today().toString(), "-5", null);
        String path = "/api/periods/" + month() + "/summary";
        JsonNode before = read(household.owner().get(path));

        correct(household.owner(), account, "-1000");
        UUID other = createAccount(household.owner(), "Other", null);
        correct(household.owner(), other, "5000");

        assertThat(read(household.owner().get(path))).isEqualTo(before);
    }

    // -------------------------------------------------------------------------- the check-in

    @Test
    void the_checkin_queue_the_count_and_the_income_lines_leave_it_out() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        correct(household.owner(), account, "-400"); // an outflow with no category
        UUID other = createAccount(household.owner(), "Other", null);
        correct(household.owner(), other, "900"); // an inflow
        UUID household_ = householdId();

        assertThat(checkInLedger.uncategorised(household_, "GBP", FROM, TO, PageRequest.of(0, 50)))
                .isEmpty();
        assertThat(checkInLedger.countUncategorised(household_, "GBP", FROM, TO)).isZero();
        assertThat(checkInLedger.inflows(household_, "GBP", FROM, TO, PageRequest.of(0, 50)))
                .isEmpty();
        assertThat(
                        checkInLedger.unattachedOutflows(
                                household_, "GBP", FROM, TO, PageRequest.of(0, 50)))
                .isEmpty();
    }

    @Test
    void the_checkin_other_currency_count_leaves_it_out() {
        Household household = seedHousehold();
        ApiResponse euro =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":\"Euro\",\"type\":\"CHECKING\",\"currency\":\"EUR\","
                                        + "\"openingBalance\":\"0\"}");
        UUID account = UUID.fromString(euro.stringField("id"));
        correct(household.owner(), account, "75");

        assertThat(checkInLedger.countInOtherCurrencies(householdId(), "GBP", FROM, TO)).isZero();
    }

    // ------------------------------------------------------------- plan links, envelopes, etc.

    @Test
    void plan_candidates_offer_nothing_and_a_hand_attach_is_refused() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID bill = bill(household.owner());
        UUID correction = correct(household.owner(), account, "10"); // -90

        JsonNode candidates =
                read(household.owner().get("/api/transactions/" + correction + "/plan-candidates"));
        ApiResponse attach =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + correction + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"rememberRule\":false}"
                                        .formatted(bill, today()));

        assertThat(candidates.get("kind").asString()).isEqualTo("NONE");
        assertThat(candidates.get("reason").asString()).isEqualTo("BALANCE_CORRECTION");
        assertThat(attach.status()).as(attach.body()).isEqualTo(422);
        assertThat(attach.stringField("code")).isEqualTo("plan-link-not-applicable");
    }

    @Test
    void the_bills_pick_list_for_an_occurrence_does_not_offer_it() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID bill = bill(household.owner());
        UUID correction = correct(household.owner(), account, "10");

        JsonNode picks =
                read(
                        household
                                .owner()
                                .get(
                                        "/api/bills/"
                                                + bill
                                                + "/occurrences/"
                                                + today()
                                                + "/transaction-candidates"));

        assertThat(picks.toString()).doesNotContain(correction.toString());
    }

    @Test
    void it_cannot_be_put_in_an_envelope() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID correction = correct(household.owner(), account, "10");
        ApiResponse envelope =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                "{\"name\":\"Food\",\"period\":\"%s\",\"amount\":\"400.00\"}"
                                        .formatted(month()));
        assertThat(envelope.status()).as(envelope.body()).isEqualTo(201);

        ApiResponse filed =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(correction));

        assertThat(filed.status()).as(filed.body()).isEqualTo(409);
        assertThat(filed.stringField("code")).isEqualTo("balance-correction-fixed");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelope_entries", Long.class))
                .isZero();
    }

    @Test
    void it_cannot_be_paired_into_a_transfer() {
        Household household = seedHousehold();
        UUID from = createAccount(household.owner(), "Current", null);
        UUID to = createAccount(household.owner(), "Savings", null);
        UUID correction = correct(household.owner(), from, "10"); // -90
        UUID match = createTransaction(household.owner(), to, today().toString(), "90", null);

        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + correction + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":0,\"withVersion\":0}"
                                        .formatted(match));

        assertThat(paired.status()).as(paired.body()).isEqualTo(409);
        assertThat(paired.stringField("code")).isEqualTo("balance-correction-fixed");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void it_cannot_be_linked_to_a_debt_payment() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID debt = createDebt(household.owner(), "Visa", "6180.00", "22.900", "185.00", null);
        UUID correction = correct(household.owner(), account, "10");

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/debts/" + debt + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"90.00\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), correction));

        assertThat(linked.status()).as(linked.body()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class)).isZero();
    }

    @Test
    void it_cannot_be_linked_to_a_goal_contribution() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        ApiResponse goal =
                household
                        .owner()
                        .post("/api/goals", "{\"name\":\"Fund\",\"targetAmount\":\"6000\"}");
        assertThat(goal.status()).as(goal.body()).isEqualTo(201);
        UUID correction = correct(household.owner(), account, "10");

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/goals/" + goal.stringField("id") + "/contributions",
                                "{\"amount\":\"90.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), correction));

        assertThat(linked.status()).as(linked.body()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM goal_contributions", Long.class))
                .isZero();
    }

    @Test
    void it_cannot_be_received_as_a_paycheck() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        ApiResponse source =
                household
                        .owner()
                        .post(
                                "/api/income",
                                """
                                {"name":"Salary","amount":"200.00","accountId":"%s",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                                """
                                        .formatted(account));
        assertThat(source.status()).as(source.body()).isEqualTo(201);
        UUID correction = correct(household.owner(), account, "300"); // +200

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + correction + "/plan-link",
                                "{\"incomeSourceId\":\"%s\",\"payDate\":\"%s\"}"
                                        .formatted(
                                                source.stringField("id"),
                                                today().withDayOfMonth(1)));

        assertThat(linked.status()).as(linked.body()).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM income_receipts", Long.class))
                .isZero();
    }

    // --------------------------------------------------------------------- imports and cards

    @Test
    void a_statement_line_is_never_matched_to_it_and_it_is_never_a_pairing_candidate() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID typed = createTransaction(household.owner(), account, today().toString(), "-5", null);
        UUID correction = correct(household.owner(), account, "-400"); // -495 more, same day

        List<UUID> inAccount =
                importLedger.findInAccountBetween(householdId(), account, FROM, TO).stream()
                        .map(row -> row.transactionId())
                        .toList();
        List<UUID> pairable =
                importLedger
                        .findUnpairedBetween(householdId(), List.of(account), false, FROM, TO)
                        .stream()
                        .map(row -> row.transactionId())
                        .toList();

        assertThat(inAccount).containsExactly(typed).doesNotContain(correction);
        assertThat(pairable).containsExactly(typed).doesNotContain(correction);
    }

    @Test
    void a_card_correction_is_not_a_card_item_and_the_card_still_owes_it() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":\"Visa\",\"type\":\"CREDIT_CARD\",\"currency\":\"GBP\","
                                        + "\"openingBalance\":\"0\"}");
        UUID card = UUID.fromString(created.stringField("id"));
        createTransaction(household.owner(), card, today().toString(), "-50", null);

        correct(household.owner(), card, "-250"); // -200 more

        JsonNode view = read(household.owner().get("/api/accounts/" + card + "/card"));
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-250.0000");
        assertThat(view.get("unpaidCount").asLong()).isEqualTo(1);
        assertThat(view.get("unpaidTotal").asString()).isEqualTo("50.0000");
        assertThat(view.get("owed").asString()).isEqualTo("250.0000");
    }

    @Test
    void it_cannot_be_ticked_as_a_card_item() {
        Household household = seedHousehold();
        UUID card = cardAccount(household.owner());
        UUID payer = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), card, today().toString(), "-50", null);
        UUID correction = correct(household.owner(), card, "-250"); // -200 more
        BigDecimal cardBalance = accountBalance(household.owner(), card);
        BigDecimal payerBalance = accountBalance(household.owner(), payer);
        String unpaid =
                read(household.owner().get("/api/accounts/" + card + "/card"))
                        .get("unpaidTotal")
                        .asString();
        long rows = jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);

        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/card-payments",
                                """
                                {"fromAccountId":"%s","amount":"100.00","date":"%s","itemIds":["%s"]}
                                """
                                        .formatted(payer, today(), correction));

        assertThat(paid.status()).as(paid.body()).isEqualTo(400);
        assertThat(paid.body()).contains("not-a-card-item");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_item_payments", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(rows);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo(cardBalance);
        assertThat(accountBalance(household.owner(), payer)).isEqualByComparingTo(payerBalance);
        assertThat(
                        read(household.owner().get("/api/accounts/" + card + "/card"))
                                .get("unpaidTotal")
                                .asString())
                .isEqualTo(unpaid);
        assertThat(household.owner().delete("/api/transactions/" + correction).status())
                .isEqualTo(204);
    }

    @Test
    void the_database_refuses_an_allocation_against_it_too() {
        Household household = seedHousehold();
        UUID card = cardAccount(household.owner());
        UUID payer = createAccount(household.owner(), "Current", null);
        UUID correction = correct(household.owner(), card, "-200");
        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/card-payments",
                                """
                                {"fromAccountId":"%s","amount":"100.00","date":"%s","itemIds":[]}
                                """
                                        .formatted(payer, today()));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        UUID payment =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ? AND amount > 0",
                        UUID.class,
                        card);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        """
                                        INSERT INTO card_item_payments
                                            (id, household_id, item_id, payment_id, amount)
                                        VALUES (gen_random_uuid(), ?, ?, ?, 10)
                                        """,
                                        householdId(),
                                        correction,
                                        payment))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_item_payments", Long.class))
                .isZero();
    }

    private UUID cardAccount(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        "{\"name\":\"Visa\",\"type\":\"CREDIT_CARD\",\"currency\":\"GBP\","
                                + "\"openingBalance\":\"0\"}");
        return UUID.fromString(created.stringField("id"));
    }

    // --------------------------------------------------------------------------- net worth

    @Test
    void the_day_totals_net_worth_history_rolls_forward_include_it() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        correct(household.owner(), account, "40"); // -60 today

        var days = transactions.dayTotals(householdId());

        assertThat(days).hasSize(1);
        assertThat(days.getFirst().total()).isEqualByComparingTo("-60");
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("40.0000");
    }

    private UUID bill(ApiClient client) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"Gym","expectedAmount":"90.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """);
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }
}
