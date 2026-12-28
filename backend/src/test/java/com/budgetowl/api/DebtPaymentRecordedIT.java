package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * A manual debt payment with "Paid from" can record its own money-out transaction (ADR-0045, #88),
 * as a bill's "Paid from" does. Pay extra is the same {@code POST}; the check-in's surplus is
 * covered at the end.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPaymentRecordedIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------------ recording

    @Test
    void paying_from_an_account_with_the_flag_moves_the_accounts_balance() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(logged.body()).contains("\"recordedTransaction\":true");
        UUID transaction = UUID.fromString(logged.stringField("transactionId"));
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("50.0000");
        var row =
                jdbc.queryForMap(
                        """
                        SELECT t.account_id, t.date::text AS date, t.amount, p.name AS payee,
                               t.category_id, t.status
                          FROM transactions t LEFT JOIN payees p ON p.id = t.payee_id
                         WHERE t.id = ?
                        """,
                        transaction);
        assertThat(row.get("account_id")).isEqualTo(checking);
        assertThat(row.get("date")).isEqualTo(today().toString());
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("-50.00");
        assertThat(row.get("payee")).isEqualTo("Visa");
        assertThat(row.get("category_id")).as("no bill pays this debt, so no category").isNull();
        assertThat(row.get("status")).isEqualTo("CLEARED");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM debt_payments", Boolean.class))
                .isTrue();
        // The debt side is exactly as it was.
        assertThat(household.owner().get("/api/debts/" + visa).stringField("balance"))
                .isEqualTo(balanceAfter(logged));
    }

    @Test
    void a_debt_paid_by_a_bill_files_the_recorded_payment_under_the_bills_category() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID category = createCategory(household.owner(), "Loans", "EXPENSE", null);
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Car loan","expectedAmount":"342.00","categoryId":"%s",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":24}}
                                """
                                        .formatted(category));
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);
        UUID car =
                createDebt(
                        household.owner(),
                        "Car loan",
                        "9000.00",
                        "6.400",
                        "342.00",
                        UUID.fromString(bill.stringField("id")));

        ApiResponse logged = pay(household.owner(), car, checking, "100.00", "true");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT category_id FROM transactions WHERE id = ?",
                                UUID.class,
                                UUID.fromString(logged.stringField("transactionId"))))
                .isEqualTo(category);
    }

    @Test
    void a_phone_paying_over_a_bearer_token_records_it_the_same() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(pay(phone, visa, checking, "50.00", "true").status()).isEqualTo(201);

        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("50.0000");
    }

    // --------------------------------------------------------------------------------- undo

    @Test
    void deleting_the_payment_removes_the_transaction_it_recorded() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");

        ApiResponse undone =
                household
                        .owner()
                        .delete("/api/debts/" + visa + "/payments/" + logged.stringField("id"));

        assertThat(undone.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(household.owner().get("/api/debts/" + visa).stringField("balance"))
                .isEqualTo("6180.0000");
    }

    @Test
    void deleting_a_payment_that_was_only_linked_keeps_the_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID typed =
                createTransaction(household.owner(), checking, today().toString(), "-50.00", null);
        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                """
                                {"paidDate":"%s","amount":"50.00","transactionId":"%s"}
                                """
                                        .formatted(today(), typed));
        assertThat(linked.body()).contains("\"recordedTransaction\":false");

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/debts/"
                                                + visa
                                                + "/payments/"
                                                + linked.stringField("id"))
                                .status())
                .isEqualTo(204);

        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("50.0000");
    }

    @Test
    void deleting_the_payment_is_refused_while_the_bank_has_a_say_in_its_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", "2211");
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        String path = "/api/debts/" + visa + "/payments/" + logged.stringField("id");

        for (String settled :
                List.of(
                        "UPDATE transactions SET status = 'RECONCILED'",
                        "UPDATE transactions SET status = 'CLEARED', external_id = 'bank-line-1'")) {
            jdbc.update(settled);
            ApiResponse refused = household.owner().delete(path);
            assertThat(refused.status()).as(settled).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("debt-payment-transaction-linked");
            assertThat(count("transactions")).isEqualTo(1);
            assertThat(count("debt_payments")).isEqualTo(1);
        }

        jdbc.update("UPDATE transactions SET status = 'CLEARED', external_id = NULL");
        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(count("transactions")).isZero();
    }

    // ---------------------------------------------------------------------------- older shape

    @Test
    void the_older_request_shape_records_no_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse older = pay(household.owner(), visa, checking, "50.00", null);
        ApiResponse explicitlyOff = pay(household.owner(), visa, checking, "20.00", "false");

        assertThat(older.status()).isEqualTo(201);
        assertThat(older.body()).contains("\"recordedTransaction\":false");
        assertThat(older.body()).contains("\"transactionId\":null");
        assertThat(explicitlyOff.status()).isEqualTo(201);
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("100.0000");
        assertThat(older.stringField("paidFromAccountId")).isEqualTo(checking.toString());
    }

    // ---------------------------------------------------------------------------------- edits

    @Test
    void editing_the_amount_and_date_amends_the_recorded_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        UUID transaction = UUID.fromString(logged.stringField("transactionId"));
        LocalDate earlier = today().minusDays(3);

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + visa + "/payments/" + logged.stringField("id"),
                                "{\"amount\":\"80.00\",\"paidDate\":\"%s\",\"version\":%d}"
                                        .formatted(earlier, logged.numberField("version")));

        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("20.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT date::text FROM transactions WHERE id = ?",
                                String.class,
                                transaction))
                .isEqualTo(earlier.toString());
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_reconciled_or_adopted_transaction_is_not_rewritten_by_an_amount_edit() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        String path = "/api/debts/" + visa + "/payments/" + logged.stringField("id");
        long version = logged.numberField("version");

        jdbc.update("UPDATE transactions SET status = 'RECONCILED'");
        ApiResponse refused =
                household
                        .owner()
                        .patch(path, "{\"amount\":\"80.00\",\"version\":%d}".formatted(version));
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("debt-payment-transaction-linked");

        jdbc.update("UPDATE transactions SET status = 'CLEARED', external_id = 'bank-line-1'");
        ApiResponse adopted =
                household
                        .owner()
                        .patch(path, "{\"amount\":\"80.00\",\"version\":%d}".formatted(version));
        assertThat(adopted.status()).isEqualTo(409);
        assertThat(adopted.stringField("code")).isEqualTo("debt-payment-transaction-linked");

        // Neither the payment nor the transaction moved.
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("50.0000");
        assertThat(jdbc.queryForObject("SELECT amount FROM debt_payments", BigDecimal.class))
                .isEqualByComparingTo("50.00");
        // A note-only edit is fine.
        assertThat(
                        household
                                .owner()
                                .patch(path, "{\"note\":\"x\",\"version\":%d}".formatted(version))
                                .status())
                .isEqualTo(200);
    }

    @Test
    void a_recorded_payment_refuses_a_new_link_or_a_different_account() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        String path = "/api/debts/" + visa + "/payments/" + logged.stringField("id");
        long version = logged.numberField("version");

        for (String body :
                List.of(
                        "{\"paidFromAccountId\":\"%s\",\"version\":%d}".formatted(savings, version),
                        "{\"paidFromAccountId\":null,\"version\":%d}".formatted(version),
                        "{\"transactionId\":null,\"version\":%d}".formatted(version))) {
            ApiResponse refused = household.owner().patch(path, body);
            assertThat(refused.status()).as(body).isEqualTo(409);
            assertThat(refused.stringField("code"))
                    .as(body)
                    .isEqualTo("debt-payment-transaction-linked");
        }
        // Naming the account it already has is not a change.
        assertThat(
                        household
                                .owner()
                                .patch(
                                        path,
                                        "{\"paidFromAccountId\":\"%s\",\"version\":%d}"
                                                .formatted(checking, version))
                                .status())
                .isEqualTo(200);
    }

    @Test
    void a_recorded_transaction_now_half_of_a_transfer_is_not_amended_or_deleted_by_the_payment() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        UUID spending = UUID.fromString(logged.stringField("transactionId"));
        UUID in = createTransaction(household.owner(), savings, today().toString(), "50.00", null);
        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + spending + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                in,
                                                household
                                                        .owner()
                                                        .get("/api/transactions/" + spending)
                                                        .numberField("version"),
                                                household
                                                        .owner()
                                                        .get("/api/transactions/" + in)
                                                        .numberField("version")));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        String path = "/api/debts/" + visa + "/payments/" + logged.stringField("id");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"amount\":\"80.00\",\"version\":%d}"
                                        .formatted(logged.numberField("version")));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT amount FROM transactions WHERE id = ?",
                                BigDecimal.class,
                                spending))
                .isEqualByComparingTo("-50.00");

        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(count("transactions")).as("both legs of the transfer survive").isEqualTo(2);
    }

    @Test
    void deleting_the_recorded_transaction_from_the_ledger_leaves_the_payment_standing() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");

        assertThat(
                        household
                                .owner()
                                .delete("/api/transactions/" + logged.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM debt_payments", Boolean.class))
                .isFalse();
        // And the payment can still be edited and deleted.
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/debts/"
                                                + visa
                                                + "/payments/"
                                                + logged.stringField("id"),
                                        "{\"amount\":\"60.00\",\"version\":%d}"
                                                .formatted(logged.numberField("version")))
                                .status())
                .isEqualTo(200);
    }

    // ------------------------------------------------------------------------------- refusals

    @Test
    void refuses_recording_without_an_account() {
        Household household = seedHousehold();
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"recordTransaction\":true}"
                                        .formatted(today()));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("needs-paid-from");
        assertThat(count("debt_payments")).isZero();
    }

    @Test
    void refuses_recording_a_payment_that_already_names_its_transaction() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        UUID typed =
                createTransaction(household.owner(), checking, today().toString(), "-50.00", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                """
                                {"paidDate":"%s","amount":"50.00","paidFromAccountId":"%s",
                                 "transactionId":"%s","recordTransaction":true}
                                """
                                        .formatted(today(), checking, typed));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("one-or-the-other");
        assertThat(count("debt_payments")).isZero();
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void refuses_an_archived_account_and_an_account_in_another_currency() {
        Household household = seedHousehold();
        UUID archived = createAccount(household.owner(), "Old", null);
        UUID dollars = createAccount(household.owner(), "Dollars", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        assertThat(household.owner().post("/api/accounts/" + archived + "/archive", null).status())
                .isEqualTo(200);
        jdbc.update("UPDATE accounts SET currency = 'USD' WHERE id = ?", dollars);

        ApiResponse archivedRefusal = pay(household.owner(), visa, archived, "50.00", "true");
        ApiResponse currencyRefusal = pay(household.owner(), visa, dollars, "50.00", "true");

        assertThat(archivedRefusal.status()).isEqualTo(409);
        assertThat(archivedRefusal.stringField("code")).isEqualTo("account-archived");
        assertThat(currencyRefusal.status()).isEqualTo(400);
        assertThat(currencyRefusal.body()).contains("currency-mismatch");
        assertThat(count("debt_payments")).isZero();
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_card_ledger_debt_takes_no_manual_payment_recorded_or_not() {
        Household household = seedHousehold();
        UUID card = createAccountOfType(household.owner(), "Visa card", "CREDIT_CARD");
        UUID checking = createAccount(household.owner(), "Current", null);
        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        UUID debt = UUID.fromString(added.stringField("id"));

        ApiResponse refused = pay(household.owner(), debt, checking, "50.00", "true");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(count("transactions")).isZero();
    }

    @Test
    void a_viewer_cannot_record_a_payment_and_a_missing_csrf_token_is_refused() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        String path = "/api/debts/" + visa + "/payments";

        assertThat(pay(household.viewer(), visa, checking, "10.00", "true").status())
                .isEqualTo(403);
        assertThat(household.viewer().delete(path + "/" + logged.stringField("id")).status())
                .isEqualTo(403);
        ApiClient noToken = household.owner().withoutCsrfToken();
        ApiResponse post =
                noToken.post(
                        path,
                        "{\"paidDate\":\"%s\",\"amount\":\"10.00\",\"paidFromAccountId\":\"%s\",\"recordTransaction\":true}"
                                .formatted(today(), checking));
        ApiResponse delete = noToken.delete(path + "/" + logged.stringField("id"));
        assertThat(post.status()).isEqualTo(403);
        assertThat(post.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(delete.status()).isEqualTo(403);
        assertThat(delete.stringField("code")).isEqualTo("csrf-token-required");

        assertThat(count("debt_payments")).isEqualTo(1);
        assertThat(count("transactions")).isEqualTo(1);
    }

    // ----------------------------------------------------------------------- cross household

    @Test
    void another_households_account_debt_and_recorded_transaction_are_404_never_403() {
        Household household = seedHousehold();
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        Theirs theirs = seedASecondHousehold();

        ApiResponse foreignAccount =
                pay(household.owner(), visa, theirs.account(), "50.00", "true");
        ApiResponse foreignDebt =
                pay(
                        household.owner(),
                        theirs.debt(),
                        createAccount(household.owner(), "Current", null),
                        "50.00",
                        "true");
        ApiResponse foreignDelete =
                household
                        .owner()
                        .delete("/api/debts/" + theirs.debt() + "/payments/" + theirs.payment());
        ApiResponse foreignLink =
                household
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), theirs.transaction()));

        for (ApiResponse refused :
                List.of(foreignAccount, foreignDebt, foreignDelete, foreignLink)) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        }
        assertThat(count("debt_payments")).as("only theirs").isEqualTo(1);
        assertThat(count("transactions")).as("only theirs").isEqualTo(1);
    }

    // --------------------------------------------------------------------------------- races

    @Test
    void two_payments_submitted_at_once_each_record_exactly_one_transaction() throws Exception {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return pay(client, visa, checking, "30.00", "true");
                            }));
        }
        start.countDown();
        for (Future<ApiResponse> result : results) {
            assertThat(result.get(60, TimeUnit.SECONDS).status()).isEqualTo(201);
        }
        pool.shutdown();

        assertThat(count("debt_payments")).isEqualTo(2);
        assertThat(count("transactions")).isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(DISTINCT transaction_id) FROM debt_payments",
                                Long.class))
                .isEqualTo(2L);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("40.0000");
    }

    @Test
    void a_delete_racing_an_edit_leaves_the_payment_and_its_transaction_together_or_neither()
            throws Exception {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", null);
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);

        for (int round = 0; round < 3; round++) {
            ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
            String path = "/api/debts/" + visa + "/payments/" + logged.stringField("id");
            long version = logged.numberField("version");
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<ApiResponse> edit =
                    pool.submit(
                            () -> {
                                start.await();
                                return household
                                        .owner()
                                        .patch(
                                                path,
                                                "{\"amount\":\"80.00\",\"version\":%d}"
                                                        .formatted(version));
                            });
            Future<ApiResponse> undo =
                    pool.submit(
                            () -> {
                                start.await();
                                return household.member().delete(path);
                            });
            start.countDown();
            assertThat(edit.get(60, TimeUnit.SECONDS).status()).isIn(200, 404, 409);
            assertThat(undo.get(60, TimeUnit.SECONDS).status()).isIn(204, 404);
            pool.shutdown();

            assertThat(count("transactions")).isEqualTo(count("debt_payments"));
            assertThat(accountBalance(household.owner(), checking))
                    .isIn(new BigDecimal("100.0000"), new BigDecimal("20.0000"));
            // Clear the round.
            household.owner().delete(path);
            assertThat(count("transactions")).isZero();
        }
    }

    // ----------------------------------------------------------------------------- import

    @Test
    void an_import_of_a_statement_with_the_payment_offers_it_as_the_same_one() {
        Household household = seedHousehold();
        UUID checking = createAccount(household.owner(), "Current", "2211");
        UUID visa = createDebt(household.owner(), "Visa", "6180.00", "22.900", "118.00", null);
        ApiResponse logged = pay(household.owner(), visa, checking, "50.00", "true");
        UUID spending = UUID.fromString(logged.stringField("transactionId"));
        jdbc.update("UPDATE transactions SET date = DATE '2026-08-20' WHERE id = ?", spending);

        ApiResponse previewed =
                preview(
                        household.owner(),
                        checking,
                        "CSV",
                        utf8("Date,Payee,Reference,Amount\n21/08/2026,VISA PAYMENT,R1,-50.00\n"),
                        CSV_OPTIONS);

        assertThat(previewed.status()).as(previewed.body()).isEqualTo(200);
        JsonNode attention = JSON.readTree(previewed.body()).get("attention").get(0);
        assertThat(attention.get("kind").asString()).isEqualTo("SUSPECTED_DUPLICATE");
        assertThat(attention.get("likelyMatch").get("transactionId").asString())
                .isEqualTo(spending.toString());
    }

    // ------------------------------------------------------------------------------- linking

    @Test
    void a_transaction_a_payment_recorded_cannot_be_attached_to_anything_else() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Current", null);
        UUID visa = createDebt(owner, "Visa", "6180.00", "22.900", "118.00", null);
        UUID other = createDebt(owner, "Store card", "500.00", "20.0", "25.00", null);
        String spending = pay(owner, visa, checking, "50.00", "true").stringField("transactionId");
        UUID goal =
                UUID.fromString(
                        owner.post("/api/goals", "{\"name\":\"Fund\",\"targetAmount\":\"6000\"}")
                                .stringField("id"));
        ApiResponse envelope =
                owner.post(
                        "/api/envelopes",
                        "{\"name\":\"Groceries\",\"period\":\"2026-08\",\"amount\":\"400.00\"}");

        List<ApiResponse> refusals =
                List.of(
                        owner.post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"80.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), spending)),
                        owner.post(
                                "/api/debts/" + other + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"50.00\",\"transactionId\":\"%s\"}"
                                        .formatted(today(), spending)),
                        owner.post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(spending)));

        for (ApiResponse refused : refusals) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code"))
                    .isEqualTo("transaction-recorded-by-debt-payment");
        }
        assertThat(count("goal_contributions")).isZero();
        assertThat(count("debt_payments")).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------- helpers

    private ApiResponse pay(
            ApiClient client, UUID debt, UUID account, String amount, String record) {
        return client.post(
                "/api/debts/" + debt + "/payments",
                """
                {"paidDate":"%s","amount":"%s","paidFromAccountId":"%s"%s}
                """
                        .formatted(
                                today(),
                                amount,
                                account,
                                record == null ? "" : ",\"recordTransaction\":" + record));
    }

    private static String balanceAfter(ApiResponse logged) {
        return logged.stringField("balanceAfter");
    }

    private UUID createAccountOfType(ApiClient client, String name, String type) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"-100.0000"}
                        """
                                .formatted(name, type));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** The second household's ids: an account, a debt, a recorded payment and its transaction. */
    private record Theirs(UUID account, UUID debt, UUID payment, UUID transaction) {}

    private Theirs seedASecondHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID transaction = UUID.randomUUID();
        UUID debt = UUID.randomUUID();
        UUID payment = UUID.randomUUID();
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
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Grace''s current',"
                                            + " 'CHECKING', 'GBP', 0.0000)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, DATE '2026-07-01',"
                                            + " -4321.0000)",
                                    transaction,
                                    household,
                                    account);
                            jdbc.update(
                                    "INSERT INTO debts (id, household_id, name, kind, type,"
                                            + " currency, apr, minimum_payment, anchor_balance,"
                                            + " anchor_date, balance_source) VALUES (?, ?,"
                                            + " 'Grace''s loan', 'INSTALLMENT', 'CAR_LOAN', 'GBP',"
                                            + " 29.900, 342.0000, 9876.0000, DATE '2026-07-01',"
                                            + " 'CONFIRMED')",
                                    debt,
                                    household);
                            jdbc.update(
                                    "INSERT INTO debt_payments (id, household_id, debt_id,"
                                            + " paid_date, amount, interest, principal,"
                                            + " balance_after, provenance, transaction_id,"
                                            + " recorded_transaction) VALUES (?, ?, ?,"
                                            + " DATE '2026-07-15', 342.0000, 42.0000, 300.0000,"
                                            + " 9576.0000, 'USER_LOGGED', ?, true)",
                                    payment,
                                    household,
                                    debt,
                                    transaction);
                        });
        return new Theirs(account, debt, payment, transaction);
    }
}
