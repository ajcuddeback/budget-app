package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What's left counts what was spent past the plan (ADR-0064, #108). Every figure is asserted to the
 * cent, and every case ends by checking that {@code income − committed = left}, so the two new
 * terms can never be in one and not the other.
 *
 * <p>The month is the current one, because an asset's purchase and a goal's withdrawal cannot be
 * dated in the future.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OverspendingSummaryIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ envelopes

    @Test
    void an_envelope_overspent_by_200_lowers_left_by_200() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID groceries = envelope(household.owner(), "Groceries", "400.00", "Groceries");

        ApiResponse before = summary(household.owner());
        logEntry(household.owner(), groceries, "600.00", null);
        ApiResponse after = summary(household.owner());

        assertThat(before.stringField("left")).isEqualTo("2600.0000");
        assertThat(after.stringField("envelopesAllocated")).isEqualTo("400.0000");
        assertThat(after.stringField("overPlan")).isEqualTo("200.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("committed")).isEqualTo("600.0000");
        assertThat(after.stringField("left")).isEqualTo("2400.0000");
        JsonNode item = tree(after).at("/breakdown/overPlan/items/0");
        assertThat(item.get("name").asString()).isEqualTo("Groceries");
        assertThat(item.get("allocated").asString()).isEqualTo("400.0000");
        assertThat(item.get("spent").asString()).isEqualTo("600.0000");
        assertThat(item.get("amount").asString()).isEqualTo("200.0000");
        assertTies(after);
    }

    @Test
    void underspending_an_envelope_does_not_raise_left() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID groceries = envelope(household.owner(), "Groceries", "400.00", "Groceries");

        logEntry(household.owner(), groceries, "50.00", null);
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("overPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("2600.0000");
        assertTies(after);
    }

    @Test
    void everything_spent_from_an_archived_envelope_counts() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID holiday = envelope(household.owner(), "Holiday", "500.00", null);
        logEntry(household.owner(), holiday, "120.00", null);
        assertThat(household.owner().post("/api/envelopes/" + holiday + "/archive", "").status())
                .isEqualTo(200);

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("envelopesAllocated")).isEqualTo("0.0000");
        assertThat(after.stringField("overPlan")).isEqualTo("120.0000");
        assertThat(after.stringField("left")).isEqualTo("2880.0000");
        assertThat(tree(after).at("/breakdown/overPlan/items/0/archived").asBoolean()).isTrue();
        assertTies(after);
    }

    @Test
    void a_bill_paid_over_its_amount_still_counts_what_was_paid_and_nothing_twice() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID rent = bill(household.owner(), "Rent", "1200.00");

        ApiResponse paid =
                household
                        .owner()
                        .put(
                                "/api/bills/" + rent + "/occurrences/" + month().atDay(15),
                                "{\"status\":\"PAID\",\"actualAmount\":\"1400.00\","
                                        + "\"paidFromAccountId\":\"%s\"}".formatted(checking));
        ApiResponse after = summary(household.owner());

        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        // The 1,400 is the bill's own money, and the transaction it recorded is owned by the
        // occurrence: it is not also unplanned spending.
        assertThat(after.stringField("bills")).isEqualTo("1400.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("overPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("1600.0000");
        assertTies(after);
    }

    // ------------------------------------------------------------------------ unplanned spending

    @Test
    void unfiled_spending_counts_and_is_listed() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");

        createTransaction(
                household.owner(), checking, today().toString(), "-75.00", category("Eating Out"));
        createTransaction(household.owner(), checking, today().toString(), "-20.00", null);
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("95.0000");
        assertThat(after.stringField("left")).isEqualTo("2905.0000");
        JsonNode unplanned = tree(after).at("/breakdown/notInPlan");
        assertThat(unplanned.get("itemCount").asLong()).isEqualTo(2);
        assertThat(unplanned.get("truncated").asBoolean()).isFalse();
        assertThat(unplanned.get("refunds").asString()).isEqualTo("0.0000");
        assertThat(unplanned.get("goalWithdrawals").asString()).isEqualTo("0.0000");
        assertThat(unplanned.at("/items/0/amount").asString()).isEqualTo("75.0000");
        assertThat(unplanned.at("/items/0/accountName").asString()).isEqualTo("Checking");
        assertThat(unplanned.at("/items/0/date").asString()).isEqualTo(today().toString());
        assertThat(unplanned.at("/items/1/amount").asString()).isEqualTo("20.0000");
        assertTies(after);
    }

    @Test
    void a_transfer_between_your_own_accounts_does_not_count() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID savings = createAccount(household.owner(), "Savings", "2222");

        ApiResponse moved =
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"%s\",\"amount\":\"250.00\"}"
                                        .formatted(checking, savings, today()));
        ApiResponse after = summary(household.owner());

        assertThat(moved.status()).as(moved.body()).isEqualTo(201);
        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("3000.0000");
        assertTies(after);
    }

    @Test
    void a_card_payment_does_not_count_and_a_spend_on_the_card_counts_once() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD", "0.00");
        createTransaction(
                household.owner(), card, today().toString(), "-60.00", category("Shopping"));

        ApiResponse payment =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/card-payments",
                                "{\"fromAccountId\":\"%s\",\"amount\":\"60.00\",\"date\":\"%s\",\"itemIds\":[]}"
                                        .formatted(checking, today()));
        ApiResponse after = summary(household.owner());

        assertThat(payment.status()).as(payment.body()).isEqualTo(201);
        // The charge is one purchase and the payment is a transfer: 60, not 120.
        assertThat(after.stringField("notInPlan")).isEqualTo("60.0000");
        assertThat(after.stringField("left")).isEqualTo("2940.0000");
        assertTies(after);
    }

    @Test
    void an_envelope_spend_on_a_card_then_the_card_payment_counts_once() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID card = account(household.owner(), "Travel Card", "CREDIT_CARD", "0.00");
        UUID groceries = envelope(household.owner(), "Groceries", "400.00", "Groceries");

        ApiResponse entry = logEntry(household.owner(), groceries, "60.00", card);
        household
                .owner()
                .post(
                        "/api/accounts/" + card + "/card-payments",
                        "{\"fromAccountId\":\"%s\",\"amount\":\"60.00\",\"date\":\"%s\",\"itemIds\":[]}"
                                .formatted(checking, today()));
        ApiResponse after = summary(household.owner());

        assertThat(entry.status()).as(entry.body()).isEqualTo(201);
        assertThat(after.stringField("overPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("2600.0000");
        assertTies(after);
    }

    @Test
    void a_refund_does_not_reduce_the_month_and_a_month_of_inflows_never_raises_left() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID shopping = category("Shopping");

        createTransaction(household.owner(), checking, today().toString(), "-100.00", shopping);
        createTransaction(household.owner(), checking, today().toString(), "30.00", shopping);
        ApiResponse refunded = summary(household.owner());
        createTransaction(household.owner(), checking, today().toString(), "500.00", shopping);
        ApiResponse more = summary(household.owner());

        assertThat(refunded.stringField("notInPlan")).isEqualTo("100.0000");
        assertThat(tree(refunded).at("/breakdown/notInPlan/refunds").asString())
                .isEqualTo("0.0000");
        assertThat(refunded.stringField("left")).isEqualTo("2900.0000");
        assertThat(more.stringField("notInPlan")).isEqualTo("100.0000");
        assertThat(more.stringField("left")).isEqualTo("2900.0000");
        assertTies(refunded);
        assertTies(more);
    }

    @Test
    void a_goal_withdrawal_offsets_unplanned_spending() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID goal = goal(household.owner());
        contribute(household.owner(), goal, "-100.00");
        createTransaction(
                household.owner(), checking, today().toString(), "-150.00", category("Shopping"));

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("50.0000");
        assertThat(tree(after).at("/breakdown/notInPlan/goalWithdrawals").asString())
                .isEqualTo("100.0000");
        // The withdrawal never raised left either: the goal counts nothing this month.
        assertThat(after.stringField("goalsSetAside")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("2950.0000");
        assertTies(after);
    }

    @Test
    void interest_on_a_card_in_the_plan_is_not_counted_and_on_a_card_outside_it_is() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID inPlan = account(household.owner(), "Planned Card", "CREDIT_CARD", "-1000.00");
        UUID outside = account(household.owner(), "Other Card", "CREDIT_CARD", "-500.00");
        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + inPlan + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.900\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);

        assertThat(charge(household.owner(), inPlan, "18.27").status()).isEqualTo(201);
        assertThat(charge(household.owner(), outside, "5.00").status()).isEqualTo(201);
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("5.0000");
        JsonNode unplanned = tree(after).at("/breakdown/notInPlan");
        assertThat(unplanned.get("itemCount").asLong()).isEqualTo(1);
        assertThat(unplanned.at("/items/0/accountName").asString()).isEqualTo("Other Card");
        assertTies(after);
    }

    @Test
    void a_paycheck_the_deposit_of_which_was_recorded_is_not_counted() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID wages = salaryInto(household.owner(), "3000.00", checking);
        UUID shopping = category("Shopping");
        ApiResponse received =
                household
                        .owner()
                        .put(
                                "/api/income/" + wages + "/paychecks/" + month().atDay(1),
                                "{\"recordDeposit\":true}");
        assertThat(received.status()).as(received.body()).isEqualTo(200);
        // Filed as a refund in an expense category, the deposit would net against real spending.
        // It is the paycheck's money, so it must not.
        jdbc.update(
                "UPDATE transactions SET category_id = ? WHERE amount = 3000 AND account_id = ?",
                shopping,
                checking);
        createTransaction(household.owner(), checking, today().toString(), "-100.00", shopping);

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("100.0000");
        assertThat(after.stringField("left")).isEqualTo("2900.0000");
        assertTies(after);
    }

    @Test
    void an_asset_bought_from_checking_counts() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");

        ApiResponse bought =
                household
                        .owner()
                        .post("/api/assets", gold("\"paid\":\"1000.00\"," + from(checking)));
        ApiResponse after = summary(household.owner());

        assertThat(bought.status()).as(bought.body()).isEqualTo(201);
        // The gold left the account and is not free to spend.
        assertThat(after.stringField("notInPlan")).isEqualTo("1000.0000");
        assertThat(after.stringField("left")).isEqualTo("2000.0000");
        assertTies(after);
    }

    @Test
    void an_asset_sale_does_not_count_as_a_refund() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID shopping = category("Shopping");
        ApiResponse created = household.owner().post("/api/assets", gold(""));
        UUID asset = UUID.fromString(created.stringField("id"));
        ApiResponse sold =
                household
                        .owner()
                        .post(
                                "/api/assets/" + asset + "/sale",
                                "{\"date\":\"%s\",\"amount\":\"980.00\",\"intoAccountId\":\"%s\"}"
                                        .formatted(today(), checking));
        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        // Filed under an expense category, an uncounted sale would net against the spending below.
        jdbc.update(
                "UPDATE transactions SET category_id = ? WHERE amount = 980 AND account_id = ?",
                shopping,
                checking);
        createTransaction(household.owner(), checking, today().toString(), "-100.00", shopping);

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("100.0000");
        assertThat(after.stringField("left")).isEqualTo("2900.0000");
        assertTies(after);
    }

    @Test
    void another_households_rows_never_count() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        seedTheirs();

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("3000.0000");
        assertThat(tree(after).at("/breakdown/notInPlan/itemCount").asLong()).isZero();
        assertTies(after);
    }

    @Test
    void a_viewer_reads_the_same_figures_as_the_owner() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        createTransaction(household.owner(), checking, today().toString(), "-20.00", null);

        assertThat(summary(household.viewer()).stringField("notInPlan")).isEqualTo("20.0000");
        assertThat(summary(household.viewer()).body()).isEqualTo(summary(household.owner()).body());
    }

    @Test
    void a_household_that_spent_within_its_plan_sees_the_figure_it_always_did() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID groceries = envelope(household.owner(), "Groceries", "400.00", "Groceries");
        bill(household.owner(), "Rent", "1200.00");
        logEntry(household.owner(), groceries, "399.99", null);

        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("overPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("left")).isEqualTo("1400.0000");
        assertTies(after);
    }

    // ------------------------------------------------- a category is a label (#111)

    @Test
    void a_150_fee_in_a_bills_category_counts_150_whatever_the_bill_did() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID insurance = billIn(household.owner(), "Insurance", "100.00", "Other");
        ApiResponse paid =
                household
                        .owner()
                        .put(
                                "/api/bills/" + insurance + "/occurrences/" + month().atDay(15),
                                "{\"status\":\"PAID\",\"actualAmount\":\"100.00\","
                                        + "\"paidFromAccountId\":\"%s\"}".formatted(checking));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);

        createTransaction(
                household.owner(), checking, today().toString(), "-150.00", category("Other"));
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("150.0000");
        assertThat(after.stringField("committed")).isEqualTo("250.0000");
        assertThat(after.stringField("left")).isEqualTo("2750.0000");
        assertThat(tree(after).at("/breakdown/notInPlan/items")).hasSize(1);
        assertThat(tree(after).at("/breakdown/notInPlan/notCounted")).isEmpty();
        assertTies(after);
    }

    @Test
    void an_unmarked_bill_payment_counts_as_unplanned_until_it_is_attached() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        billIn(household.owner(), "Insurance", "100.00", "Other");

        createTransaction(
                household.owner(), checking, today().toString(), "-100.00", category("Other"));
        ApiResponse after = summary(household.owner());

        // The bill's 100 and the unmarked payment's 100: the trade-off of ADR-0064.
        assertThat(after.stringField("bills")).isEqualTo("100.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("100.0000");
        assertThat(after.stringField("left")).isEqualTo("2800.0000");
        assertTies(after);
    }

    @Test
    void a_row_in_an_envelopes_category_that_is_not_linked_counts_in_full() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        envelope(household.owner(), "Groceries", "400.00", "Groceries");

        createTransaction(
                household.owner(), checking, today().toString(), "-30.00", category("Groceries"));
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("overPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("notInPlan")).isEqualTo("30.0000");
        assertThat(after.stringField("left")).isEqualTo("2570.0000");
        assertTies(after);
    }

    @Test
    void the_same_row_linked_as_an_envelope_entry_counts_only_through_over_plan() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");
        UUID groceries = envelope(household.owner(), "Groceries", "400.00", "Groceries");

        logEntry(household.owner(), groceries, "450.00", checking);
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("0.0000");
        assertThat(after.stringField("overPlan")).isEqualTo("50.0000");
        assertThat(after.stringField("left")).isEqualTo("2550.0000");
        assertTies(after);
    }

    @Test
    void an_inflow_does_not_net_against_spending() {
        Household household = seedHousehold();
        salary(household.owner(), "3000.00");
        UUID checking = createAccount(household.owner(), "Checking", "1111");

        createTransaction(
                household.owner(), checking, today().toString(), "-80.00", category("Groceries"));
        createTransaction(
                household.owner(), checking, today().toString(), "20.00", category("Groceries"));
        createTransaction(household.owner(), checking, today().toString(), "2620.00", null);
        ApiResponse after = summary(household.owner());

        assertThat(after.stringField("notInPlan")).isEqualTo("80.0000");
        assertThat(after.stringField("left")).isEqualTo("2920.0000");
        assertThat(tree(after).at("/breakdown/notInPlan/refunds").asString()).isEqualTo("0.0000");
        assertTies(after);
    }

    // ------------------------------------------------------------------------------- internals

    private ApiResponse summary(ApiClient client) {
        ApiResponse response = client.get("/api/periods/" + month() + "/summary");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response;
    }

    /** {@code income − committed = left}, to the cent, whatever else the case asserted. */
    private static void assertTies(ApiResponse summary) {
        BigDecimal income = new BigDecimal(summary.stringField("income"));
        BigDecimal committed = new BigDecimal(summary.stringField("committed"));
        assertThat(income.subtract(committed))
                .isEqualByComparingTo(new BigDecimal(summary.stringField("left")));
    }

    private static JsonNode tree(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    private UUID category(String name) {
        return seededCategoryId(name);
    }

    private UUID salary(ApiClient client, String amount) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s","schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """
                                .formatted(amount));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID salaryInto(ApiClient client, String amount, UUID account) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s","accountId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1}}
                        """
                                .formatted(amount, account));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(name, amount));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID billIn(ApiClient client, String name, String amount, String categoryName) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s","categoryId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(name, amount, category(categoryName)));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID envelope(ApiClient client, String name, String amount, String categoryName) {
        ApiResponse response =
                client.post(
                        "/api/envelopes",
                        """
                        {"name":"%s","period":"%s","amount":"%s","categoryId":%s}
                        """
                                .formatted(
                                        name,
                                        month(),
                                        amount,
                                        categoryName == null
                                                ? "null"
                                                : "\"" + category(categoryName) + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create an envelope: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private ApiResponse logEntry(ApiClient client, UUID envelope, String amount, UUID paidWith) {
        ApiResponse response =
                client.post(
                        "/api/envelopes/" + envelope + "/entries",
                        "{\"amount\":\"%s\",\"date\":\"%s\"%s}"
                                .formatted(
                                        amount,
                                        today(),
                                        paidWith == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + paidWith + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not log an entry: " + response.body());
        }
        return response;
    }

    private UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, type, opening));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private ApiResponse charge(ApiClient client, UUID card, String amount) {
        return client.post(
                "/api/accounts/" + card + "/card-charges",
                "{\"kind\":\"INTEREST\",\"amount\":\"%s\",\"date\":\"%s\"}"
                        .formatted(amount, today()));
    }

    private UUID goal(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/goals", "{\"name\":\"Emergency fund\",\"targetAmount\":\"6000\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private void contribute(ApiClient client, UUID goal, String amount) {
        ApiResponse response =
                client.post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"amount\":\"%s\",\"date\":\"%s\"}".formatted(amount, today()));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
    }

    private static String from(UUID account) {
        return "\"paidFromAccountId\":\"" + account + "\"";
    }

    /** Ten ounces of gold, with whatever else the body is given. */
    private static String gold(String extra) {
        return """
               {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
                "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
                "valueAsOf":"%s","currency":"GBP"%s}
               """
                .formatted(today(), extra.isEmpty() ? "" : "," + extra);
    }

    /** A second household with spending in it, which this household must never see. */
    private void seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Hers', 'CHECKING',"
                                            + " 'GBP', 50)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, ?, -500.00)",
                                    UUID.randomUUID(),
                                    household,
                                    account,
                                    today());
                        });
    }
}
