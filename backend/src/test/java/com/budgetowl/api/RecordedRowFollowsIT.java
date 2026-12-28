package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A row a plan item recorded, edited in Transactions, takes the plan item with it (#176, G5): the
 * debt payment, the paycheck and the bill follow the row's new amount, and the account and the item
 * never disagree. What cannot follow is refused, saying where to change it.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"GoalService#on", "IncomeService#on"},
        writers = {
            com.budgetowl.goal.service.GoalService.class,
            com.budgetowl.income.service.IncomeService.class
        })
class RecordedRowFollowsIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static UUID loan(ApiClient owner) {
        return UUID.fromString(
                owner.post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                 "balance":"10000.00","balanceDate":"%s","apr":"6",
                                 "minimumPayment":"300.00"}
                                """
                                        .formatted(today().withDayOfMonth(1)))
                        .stringField("id"));
    }

    private static ApiResponse logFrom(ApiClient owner, UUID debt, UUID account, String extra) {
        return owner.post(
                "/api/debts/" + debt + "/payments",
                "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\","
                                .formatted(today(), account)
                        + "\"recordTransaction\":true"
                        + extra
                        + "}");
    }

    private ApiResponse edit(ApiClient owner, UUID row, String change) {
        long version =
                jdbc.queryForObject(
                        "SELECT version FROM transactions WHERE id = ?", Long.class, row);
        return owner.patch(
                "/api/transactions/" + row, "{%s,\"version\":%d}".formatted(change, version));
    }

    private static BigDecimal amountOf(ApiClient owner, UUID debt) {
        return new BigDecimal(
                owner.get("/api/debts/" + debt + "/payments")
                        .body()
                        .replaceAll("(?s).*?\"amount\":\"([0-9.]+)\".*", "$1"));
    }

    @Test
    void a_debt_payments_row_edited_in_transactions_moves_the_payment_and_the_debt() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID debt = loan(owner);
        ApiResponse logged = logFrom(owner, debt, checking, "");
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        UUID row = UUID.fromString(logged.stringField("transactionId"));
        BigDecimal debtBefore =
                new BigDecimal(owner.get("/api/debts/" + debt).stringField("balance"));

        ApiResponse edited = edit(owner, row, "\"amount\":\"-350.00\"");

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("-250.00");
        assertThat(amountOf(owner, debt)).isEqualByComparingTo("350.00");
        assertThat(new BigDecimal(owner.get("/api/debts/" + debt).stringField("balance")))
                .as("the extra 50 went to the loan")
                .isEqualByComparingTo(debtBefore.subtract(new BigDecimal("50")));
    }

    @Test
    void a_paychecks_deposit_edited_in_transactions_is_what_was_received() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        int day = Math.min(today().getDayOfMonth(), 28);
        UUID wages =
                UUID.fromString(
                        owner.post(
                                        "/api/income",
                                        """
                                        {"name":"Acme","amount":"3000.00",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d},
                                         "accountId":"%s"}
                                        """
                                                .formatted(day, checking))
                                .stringField("id"));
        String paycheck = "/api/income/" + wages + "/paychecks/" + today().withDayOfMonth(day);
        ApiResponse received = owner.put(paycheck, "{\"recordDeposit\":true}");
        assertThat(received.status()).as(received.body()).isEqualTo(200);
        UUID row = jdbc.queryForObject("SELECT transaction_id FROM income_receipts", UUID.class);

        assertThat(edit(owner, row, "\"amount\":\"3050.00\"").status()).isEqualTo(200);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT received_amount FROM income_receipts", BigDecimal.class))
                .isEqualByComparingTo("3050.00");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("3150.00");
    }

    @Test
    void a_payment_cannot_be_turned_into_money_in() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID debt = loan(owner);
        UUID row = UUID.fromString(logFrom(owner, debt, checking, "").stringField("transactionId"));

        ApiResponse refused = edit(owner, row, "\"amount\":\"300.00\"");

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(refused.body()).contains("\"reason\":\"plan-row-direction\"");
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("-200.00");
    }

    @Test
    void a_payment_toward_a_planned_extra_keeps_its_month() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID debt = loan(owner);
        UUID extra =
                UUID.fromString(
                        owner.post(
                                        "/api/debt-plan/planned-extras",
                                        "{\"month\":\"%s\",\"amount\":\"300.00\",\"debtId\":\"%s\"}"
                                                .formatted(YearMonth.from(today()), debt))
                                .stringField("id"));
        ApiResponse logged =
                logFrom(owner, debt, checking, ",\"plannedExtraId\":\"" + extra + "\"");
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        UUID row = UUID.fromString(logged.stringField("transactionId"));

        ApiResponse moved =
                edit(
                        owner,
                        row,
                        "\"date\":\"%s\"".formatted(today().withDayOfMonth(1).minusDays(1)));

        assertThat(moved.status()).as(moved.body()).isEqualTo(409);
        assertThat(moved.stringField("code"))
                .isEqualTo("transaction-counts-toward-a-planned-extra");
    }
}
