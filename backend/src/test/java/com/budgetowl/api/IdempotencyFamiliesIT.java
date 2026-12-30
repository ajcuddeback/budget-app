package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * {@code Idempotency-Key} on every money-recording endpoint (ADR-0063, #55): a retry with the same
 * key returns the first answer, and the account balance moved once.
 *
 * <p>One test per endpoint, each sending the request twice and then reading the balance of the
 * account it moves — the item alone proves nothing about the money (CLAUDE.md non-negotiable 13).
 * The weekly check-in's {@code complete} is {@link IdempotencyCheckInIT}; the mechanism itself
 * (scope, refusals, concurrency, retention) is {@link IdempotencyIT}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotencyFamiliesIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String ONE_TIME_DAY = "2099-03-28";
    private static final String MONTHLY_28 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":28}";
    private static final String ONE_TIME = "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"2099-03-28\"}";

    private static String gold() {
        return """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"GBP"}
            """
                .formatted(today());
    }

    // ------------------------------------------------------------------- transactions, transfers

    @Test
    void a_transaction_filed_in_an_envelope_is_recorded_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID envelope = envelope(household.owner(), "Groceries");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"2026-08-03\",\"amount\":\"-12.50\",\"envelopeId\":\"%s\"}"
                                .formatted(current, envelope));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("87.5000");
        assertThat(count("envelope_entries")).isEqualTo(1);
    }

    @Test
    void a_transfer_moves_money_between_the_accounts_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"2026-08-03\",\"amount\":\"30.00\"}"
                                .formatted(current, savings));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("70.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("130.0000");
        assertThat(count("transactions")).isEqualTo(2);
    }

    @Test
    void a_transfer_that_counts_toward_a_goal_records_one_contribution() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goal(household.owner(), "Holiday", savings);

        Retry.twice(
                household.owner(),
                "POST",
                "/api/transfers",
                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"2026-08-03\",\"amount\":\"30.00\",\"goalId\":\"%s\"}"
                        .formatted(current, savings, goal));

        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("70.0000");
        assertThat(count("goal_contributions")).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------- envelopes

    @Test
    void an_envelope_entry_paid_from_an_account_is_recorded_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/envelopes/" + groceries + "/entries",
                        "{\"amount\":\"86.40\",\"date\":\"2026-08-03\",\"payeeName\":\"Greenfield Market\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(current));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("13.6000");
        assertThat(household.owner().get("/api/envelopes/" + groceries).stringField("spent"))
                .isEqualTo("86.4000");
    }

    // ----------------------------------------------------------------------------------- goals

    @Test
    void a_goal_set_aside_from_an_account_is_recorded_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goal(household.owner(), "Holiday", savings);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"25.00\",\"date\":\"%s\",\"fromAccountId\":\"%s\"}"
                                .formatted(today(), current));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("75.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("125.0000");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("25.0000");
    }

    @Test
    void a_goal_withdrawal_into_an_account_is_recorded_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", "2222");
        UUID goal = goal(household.owner(), "Holiday", savings);
        household
                .owner()
                .post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"300.00\",\"date\":\"%s\"}".formatted(today()));

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"-100.00\",\"date\":\"%s\",\"intoAccountId\":\"%s\"}"
                                .formatted(today(), current));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("200.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("0.0000");
        assertThat(household.owner().get("/api/goals/" + goal).stringField("saved"))
                .isEqualTo("200.0000");
    }

    // ------------------------------------------------------------------------ income and bills

    @Test
    void a_paycheck_marked_received_deposits_once() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", MONTHLY_28, riverbank);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "PUT",
                        "/api/income/" + wages + "/paychecks/2099-03-28",
                        "{\"recordDeposit\":true}");

        assertThat(first.status()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_one_time_income_marked_received_deposits_once() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID bonus = income(household.owner(), "Bonus", "1500.00", ONE_TIME, riverbank);

        Retry.twice(
                household.owner(),
                "PUT",
                "/api/income/" + bonus + "/paychecks/" + ONE_TIME_DAY,
                "{\"recordDeposit\":true}");

        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("1600.0000");
    }

    @Test
    void a_bill_marked_paid_from_an_account_pays_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent =
                bill(
                        household.owner(),
                        "Rent",
                        "86.40",
                        "{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "PUT",
                        "/api/bills/" + rent + "/occurrences/2099-03-15",
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(current));

        assertThat(first.status()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("13.6000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_one_time_bill_marked_paid_pays_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID repair = bill(household.owner(), "Repair", "40.00", ONE_TIME);

        Retry.twice(
                household.owner(),
                "PUT",
                "/api/bills/" + repair + "/occurrences/" + ONE_TIME_DAY,
                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(current));

        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("60.0000");
    }

    // ------------------------------------------------------------------------------ debts, cards

    @Test
    void a_debt_payment_that_records_its_spending_pays_once() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/debts/" + visa + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                .formatted(today(), current));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("50.0000");
        assertThat(count("debt_payments")).isEqualTo(1);
    }

    @Test
    void pay_from_on_a_card_records_one_transfer() {
        Household household = seedHousehold();
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD");
        UUID current = createAccount(household.owner(), "Current", null);
        UUID older = createTransaction(household.owner(), card, "2026-08-01", "-40.00", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/accounts/" + card + "/card-payments",
                        "{\"fromAccountId\":\"%s\",\"amount\":\"40.00\",\"date\":\"2026-08-05\",\"itemIds\":[\"%s\"]}"
                                .formatted(current, older));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("60.0000");
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("0.0000");
    }

    @Test
    void a_lump_sum_over_several_cards_pays_each_once() {
        Household household = seedHousehold();
        UUID visa = account(household.owner(), "Visa", "CREDIT_CARD");
        UUID citi = account(household.owner(), "Citi", "CREDIT_CARD");
        UUID current = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), visa, "2026-08-01", "-40.00", null);
        createTransaction(household.owner(), citi, "2026-08-01", "-20.00", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/card-payments",
                        "{\"fromAccountId\":\"%s\",\"date\":\"2026-08-05\",\"cards\":[{\"accountId\":\"%s\",\"amount\":\"40.00\"},{\"accountId\":\"%s\",\"amount\":\"20.00\"}]}"
                                .formatted(current, visa, citi));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("40.0000");
        assertThat(accountBalance(household.owner(), visa)).isEqualByComparingTo("0.0000");
        assertThat(accountBalance(household.owner(), citi)).isEqualByComparingTo("0.0000");
    }

    @Test
    void a_card_charge_is_recorded_once() {
        Household household = seedHousehold();
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/accounts/" + card + "/card-charges",
                        "{\"kind\":\"INTEREST\",\"amount\":\"18.27\",\"date\":\"2026-08-05\"}");

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-18.2700");
        assertThat(count("transactions")).isEqualTo(1);
    }

    // ------------------------------------------------------------------- accounts and debts

    @Test
    void creating_an_account_with_an_opening_balance_creates_one() {
        Household household = seedHousehold();

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/accounts",
                        "{\"name\":\"Current\",\"type\":\"CHECKING\",\"currency\":\"GBP\",\"openingBalance\":\"250.00\"}");

        assertThat(first.status()).isEqualTo(201);
        assertThat(count("accounts")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), UUID.fromString(first.stringField("id"))))
                .isEqualByComparingTo("250.0000");
    }

    @Test
    void creating_a_debt_creates_one() {
        Household household = seedHousehold();

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/debts",
                        "{\"name\":\"Visa\",\"kind\":\"CREDIT_CARD\",\"balance\":\"6180.00\",\"balanceDate\":\"%s\",\"apr\":\"22.900\",\"minimumPayment\":\"118.00\"}"
                                .formatted(today()));

        assertThat(first.status()).isEqualTo(201);
        assertThat(count("debts")).isEqualTo(1);
    }

    @Test
    void adding_a_card_to_the_plan_adds_one_debt() {
        Household household = seedHousehold();
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD");
        createTransaction(household.owner(), card, "2026-08-01", "-300.00", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/accounts/" + card + "/debt",
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");

        assertThat(first.status()).isEqualTo(201);
        assertThat(count("debts")).isEqualTo(1);
    }

    @Test
    void adding_an_old_statement_adds_one() {
        Household household = seedHousehold();
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        long before = count("debt_anchors");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/debts/" + visa + "/past-balances",
                        "{\"date\":\"%s\",\"balance\":\"6000.00\"}"
                                .formatted(today().minusDays(30)));

        assertThat(first.status()).isEqualTo(201);
        assertThat(count("debt_anchors")).isEqualTo(before + 1);
    }

    // ------------------------------------------------------------------------------ assets

    @Test
    void selling_a_metal_into_an_account_records_the_sale_once() {
        Household household = seedHousehold();
        UUID gold = createAsset(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/assets/" + gold + "/sale",
                        "{\"date\":\"%s\",\"quantity\":\"4\",\"amount\":\"500.00\",\"intoAccountId\":\"%s\"}"
                                .formatted(today(), riverbank));

        assertThat(first.status()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("600.0000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void adding_more_of_a_metal_from_an_account_records_the_purchase_once() {
        Household household = seedHousehold();
        UUID gold = createAsset(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/assets/" + gold + "/metal-entries",
                        "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"2\",\"amount\":\"60.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(today(), riverbank));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("40.0000");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void creating_a_holding_with_what_was_paid_records_the_purchase_once() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/assets",
                        gold().replace(
                                        "\"currency\":\"GBP\"",
                                        "\"currency\":\"GBP\",\"paid\":\"70.00\",\"paidFromAccountId\":\"%s\""
                                                .formatted(riverbank)));

        assertThat(first.status()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("30.0000");
        assertThat(count("assets")).isEqualTo(1);
        assertThat(count("transactions")).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------ helpers

    private UUID envelope(ApiClient client, String name) {
        ApiResponse created =
                client.post(
                        "/api/envelopes",
                        "{\"name\":\"%s\",\"period\":\"2026-08\",\"amount\":\"400.00\"}"
                                .formatted(name));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID goal(ApiClient client, String name, UUID account) {
        ApiResponse created =
                client.post(
                        "/api/goals",
                        "{\"name\":\"%s\",\"targetAmount\":\"6000\",\"accountId\":\"%s\"}"
                                .formatted(name, account));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID income(
            ApiClient client, String name, String amount, String schedule, UUID account) {
        ApiResponse created =
                client.post(
                        "/api/income",
                        "{\"name\":\"%s\",\"amount\":\"%s\",\"schedule\":%s,\"accountId\":\"%s\"}"
                                .formatted(name, amount, schedule, account));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount, String schedule) {
        ApiResponse created =
                client.post(
                        "/api/bills",
                        "{\"name\":\"%s\",\"expectedAmount\":\"%s\",\"schedule\":%s}"
                                .formatted(name, amount, schedule));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    /** An account of the given type with nothing in it. */
    private UUID account(ApiClient client, String name, String type) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        "{\"name\":\"%s\",\"type\":\"%s\",\"currency\":\"GBP\",\"openingBalance\":\"0.00\"}"
                                .formatted(name, type));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID createAsset(ApiClient client, String body) {
        ApiResponse created = client.post("/api/assets", body);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
