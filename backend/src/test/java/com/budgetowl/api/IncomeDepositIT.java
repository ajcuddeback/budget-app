package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Receiving a paycheck can record its deposit in the source's account (ADR-0045, #87), as a bill's
 * "Paid from" records its payment. The weekly check-in's "Mark received" is this same {@code PUT}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "IncomeService#attachDeposit",
            "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean)",
            "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean)",
            "IncomeService#receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean, String)",
            "IncomeService#releaseDeposit",
            "PlanLinkService#attachToIncome"
        },
        writers = {
            com.budgetowl.income.service.IncomeService.class,
            com.budgetowl.planlink.service.PlanLinkService.class
        })
class IncomeDepositIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String PAY_DATE = "2099-03-28";
    private static final String PAYCHECK = "/paychecks/" + PAY_DATE;
    private static final String MONTHLY_28 = "{\"kind\":\"MONTHLY\",\"dayOfMonth\":28}";

    @Test
    void receiving_with_a_deposit_moves_the_sources_account_balance() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);

        ApiResponse received = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(received.status()).as(received.body()).isEqualTo(200);
        assertThat(received.body()).contains("\"recordedTransaction\":true");
        UUID deposit = UUID.fromString(received.stringField("transactionId"));
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
        var row =
                jdbc.queryForMap(
                        """
                        SELECT t.account_id, t.date::text AS date, t.amount, p.name AS payee
                          FROM transactions t LEFT JOIN payees p ON p.id = t.payee_id
                         WHERE t.id = ?
                        """,
                        deposit);
        assertThat(row.get("account_id")).isEqualTo(riverbank);
        assertThat(row.get("date")).isEqualTo(PAY_DATE);
        assertThat((java.math.BigDecimal) row.get("amount")).isEqualByComparingTo("2620.00");
        assertThat(row.get("payee")).isEqualTo("Northwind");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM income_receipts", Boolean.class))
                .isTrue();
    }

    @Test
    void a_phone_receiving_over_a_bearer_token_records_it_the_same() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(receive(phone, wages, "{\"recordDeposit\":true}").status()).isEqualTo(200);

        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
    }

    @Test
    void a_request_cannot_name_the_account_to_deposit_into() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID other = createAccount(household.owner(), "Other", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);

        ApiResponse refused =
                receive(
                        household.owner(),
                        wages,
                        "{\"recordDeposit\":true,\"accountId\":\"%s\"}".formatted(other));

        // There is no such field to send: the account is only ever the source's own.
        assertThat(refused.status()).isEqualTo(400);
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), other)).isEqualByComparingTo("100.0000");

        receive(household.owner(), wages, "{\"recordDeposit\":true}");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
        assertThat(accountBalance(household.owner(), other)).isEqualByComparingTo("100.0000");
    }

    @Test
    void undo_removes_the_deposit_it_recorded() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"recordDeposit\":true}");

        ApiResponse undone = household.owner().delete("/api/income/" + wages + PAYCHECK);

        assertThat(undone.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        assertThat(count("income_receipts")).isZero();
    }

    @Test
    void undo_of_a_linked_only_receipt_keeps_the_transaction() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID typed = createTransaction(household.owner(), riverbank, PAY_DATE, "2620.00", null);
        ApiResponse linked =
                receive(household.owner(), wages, "{\"transactionId\":\"%s\"}".formatted(typed));
        assertThat(linked.body()).contains("\"recordedTransaction\":false");

        assertThat(household.owner().delete("/api/income/" + wages + PAYCHECK).status())
                .isEqualTo(204);

        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
    }

    /**
     * 0.9.2: *Change the amount received* on a paycheck ticked with no deposit sends what
     * *Received* sends. The deposit is recorded for the new amount, once, and the account moves by
     * it.
     */
    @Test
    void changing_the_amount_of_a_receipt_with_no_deposit_records_it_at_the_new_amount() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"receivedAmount\":\"2619.98\"}");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");

        ApiResponse changed =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2500.00\",\"recordDeposit\":true,"
                                + "\"requireDeposit\":true}");

        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.body()).contains("\"recordedTransaction\":true");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2600.0000");
    }

    @Test
    void the_older_request_shape_writes_no_transaction_and_unchanged_receipts() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);

        ApiResponse received =
                receive(household.owner(), wages, "{\"receivedAmount\":\"2500.00\"}");

        assertThat(received.status()).isEqualTo(200);
        assertThat(received.body()).contains("\"recordedTransaction\":false");
        assertThat(received.body()).contains("\"transactionId\":null");
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        // An older phone re-stating it still unlinks nothing it never linked.
        assertThat(receive(household.owner(), wages, "{}").status()).isEqualTo(200);
    }

    @Test
    void a_re_put_with_a_changed_amount_updates_the_recorded_deposit() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiResponse first = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        ApiResponse again =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2500.00\",\"recordDeposit\":true}");

        assertThat(again.stringField("transactionId"))
                .isEqualTo(first.stringField("transactionId"));
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2600.0000");
        // An older phone that sends no flag keeps the deposit and its link, in step.
        ApiResponse older = receive(household.owner(), wages, "{\"receivedAmount\":\"2400.00\"}");
        assertThat(older.body()).contains("\"recordedTransaction\":true");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2500.0000");
    }

    @Test
    void a_re_put_with_the_flag_false_removes_the_deposit_it_recorded() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"recordDeposit\":true}");

        ApiResponse again = receive(household.owner(), wages, "{\"recordDeposit\":false}");

        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body()).contains("\"recordedTransaction\":false");
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @Test
    void deleting_the_recorded_deposit_leaves_the_paycheck_received_and_unlinked() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiResponse received = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/transactions/"
                                                + received.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        assertThat(count("income_receipts")).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT recorded_transaction FROM income_receipts", Boolean.class))
                .isFalse();
    }

    // ------------------------------------------------------------------------------- refusals

    @Test
    void refuses_a_source_with_no_account() {
        Household household = seedHousehold();
        UUID wages = income(household.owner(), "Northwind", "2620.00", null);

        ApiResponse refused = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(refused.body()).contains("no-account");
        assertThat(count("income_receipts")).isZero();
    }

    @Test
    void refuses_an_archived_account() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        assertThat(household.owner().post("/api/accounts/" + riverbank + "/archive", null).status())
                .isEqualTo(200);

        ApiResponse refused = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("account-archived");
        assertThat(count("income_receipts")).isZero();
    }

    @Test
    void refuses_an_account_in_another_currency() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        jdbc.update("UPDATE accounts SET currency = 'USD' WHERE id = ?", riverbank);

        ApiResponse refused = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("currency-mismatch");
        assertThat(count("income_receipts")).isZero();
    }

    @Test
    void refuses_a_deposit_that_is_both_recorded_and_linked() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID typed = createTransaction(household.owner(), riverbank, PAY_DATE, "2620.00", null);

        ApiResponse refused =
                receive(
                        household.owner(),
                        wages,
                        "{\"recordDeposit\":true,\"transactionId\":\"%s\"}".formatted(typed));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("one-or-the-other");
        assertThat(count("income_receipts")).isZero();
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void will_not_record_a_second_deposit_beside_one_that_is_only_linked() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID typed = createTransaction(household.owner(), riverbank, PAY_DATE, "2620.00", null);
        receive(household.owner(), wages, "{\"transactionId\":\"%s\"}".formatted(typed));

        ApiResponse refused = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("income-deposit-linked");
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_viewer_cannot_receive_with_a_deposit() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);

        ApiResponse refused = receive(household.viewer(), wages, "{\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(count("transactions")).isZero();
        assertThat(count("income_receipts")).isZero();
    }

    // ------------------------------------------------------------------------------- races

    @Test
    void a_double_put_writes_one_transaction() throws Exception {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return receive(client, wages, "{\"recordDeposit\":true}");
                            }));
        }
        start.countDown();
        for (Future<ApiResponse> result : results) {
            assertThat(result.get(60, TimeUnit.SECONDS).status()).isEqualTo(200);
        }
        pool.shutdown();

        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("income_receipts")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
    }

    // ------------------------------------------------------------------------------- import

    @Test
    void an_import_of_a_statement_with_the_deposit_offers_it_as_the_same_one() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", "2211");
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiResponse received = receive(household.owner(), wages, "{\"recordDeposit\":true}");
        UUID deposit = UUID.fromString(received.stringField("transactionId"));
        // The statement is for a month that exists; move the recorded row to it.
        jdbc.update("UPDATE transactions SET date = DATE '2026-08-20' WHERE id = ?", deposit);

        ApiResponse previewed =
                preview(
                        household.owner(),
                        riverbank,
                        "CSV",
                        utf8(
                                "Date,Payee,Reference,Amount\n21/08/2026,NORTHWIND PAYROLL,R1,2620.00\n"),
                        CSV_OPTIONS);

        assertThat(previewed.status()).as(previewed.body()).isEqualTo(200);
        JsonNode attention = JSON.readTree(previewed.body()).get("attention").get(0);
        assertThat(attention.get("kind").asString()).isEqualTo("SUSPECTED_DUPLICATE");
        assertThat(attention.get("likelyMatch").get("transactionId").asString())
                .isEqualTo(deposit.toString());
    }

    // ------------------------------------------------------------------------------- transfers

    @Test
    void a_recorded_deposit_paired_into_a_transfer_refuses_every_re_put_and_survives_undo() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID deposit =
                UUID.fromString(
                        receive(household.owner(), wages, "{\"recordDeposit\":true}")
                                .stringField("transactionId"));
        UUID out = createTransaction(household.owner(), savings, PAY_DATE, "-2620.00", null);
        ApiResponse paired = pair(household.owner(), deposit, out);
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);

        for (String body :
                List.of(
                        "{\"recordDeposit\":true}",
                        "{\"recordDeposit\":false}",
                        "{}",
                        "{\"receivedAmount\":\"1.00\"}",
                        "{\"recordDeposit\":true,\"transactionId\":\"%s\"}".formatted(out),
                        "{\"transactionId\":\"%s\"}".formatted(out))) {
            ApiResponse refused = receive(household.owner(), wages, body);
            assertThat(refused.status()).as(body).isEqualTo(409);
            assertThat(refused.stringField("code")).as(body).isEqualTo("income-deposit-linked");
        }

        assertThat(household.owner().delete("/api/income/" + wages + PAYCHECK).status())
                .isEqualTo(204);
        assertThat(count("income_receipts")).isZero();
        assertThat(count("transactions")).as("both legs of the transfer survive").isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isEqualTo(2L);
    }

    // ------------------------------------------------------------------------------- amend

    @Test
    void an_unchanged_re_put_does_not_touch_the_deposit() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiResponse first = receive(household.owner(), wages, "{\"recordDeposit\":true}");
        UUID deposit = UUID.fromString(first.stringField("transactionId"));
        long version = versionOfTransaction(deposit);

        assertThat(receive(household.owner(), wages, "{\"recordDeposit\":true}").status())
                .isEqualTo(200);

        assertThat(versionOfTransaction(deposit)).isEqualTo(version);
    }

    @Test
    void a_reconciled_deposit_is_not_rewritten_by_an_amount_change() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID deposit =
                UUID.fromString(
                        receive(household.owner(), wages, "{\"recordDeposit\":true}")
                                .stringField("transactionId"));
        jdbc.update("UPDATE transactions SET status = 'RECONCILED' WHERE id = ?", deposit);

        ApiResponse refused =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2500.00\",\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("income-deposit-linked");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT received_amount FROM income_receipts",
                                java.math.BigDecimal.class))
                .isEqualByComparingTo("2620.00");
        // Re-stating the same amount is still fine.
        assertThat(receive(household.owner(), wages, "{\"recordDeposit\":true}").status())
                .isEqualTo(200);
    }

    @Test
    void a_deposit_an_import_adopted_is_not_rewritten_by_an_amount_change() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", "2211");
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID deposit =
                UUID.fromString(
                        receive(household.owner(), wages, "{\"recordDeposit\":true}")
                                .stringField("transactionId"));
        jdbc.update("UPDATE transactions SET external_id = 'bank-line-1' WHERE id = ?", deposit);

        ApiResponse refused =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2500.00\",\"recordDeposit\":true}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("income-deposit-linked");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");
    }

    @Test
    void re_recording_after_the_sources_account_changed_moves_the_deposit() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID northbank = createAccount(household.owner(), "Northbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"recordDeposit\":true}");
        long version =
                household
                        .owner()
                        .get("/api/income/" + wages + "?period=2099-03")
                        .numberField("version");
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/income/" + wages,
                                        "{\"accountId\":\"%s\",\"version\":%d}"
                                                .formatted(northbank, version))
                                .status())
                .isEqualTo(200);

        ApiResponse again = receive(household.owner(), wages, "{\"recordDeposit\":true}");

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        assertThat(accountBalance(household.owner(), northbank)).isEqualByComparingTo("2720.0000");
    }

    /**
     * 0.9.2 review: *Change the amount received* after direct deposit moved banks. The clients send
     * the amount with no {@code recordDeposit}, so the deposit is amended where it is, and the new
     * account is not touched.
     */
    @Test
    void changing_the_amount_after_the_sources_account_changed_keeps_the_deposit_where_it_is() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID northbank = createAccount(household.owner(), "Northbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiResponse first = receive(household.owner(), wages, "{\"recordDeposit\":true}");
        long version =
                household
                        .owner()
                        .get("/api/income/" + wages + "?period=2099-03")
                        .numberField("version");
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/income/" + wages,
                                        "{\"accountId\":\"%s\",\"version\":%d}"
                                                .formatted(northbank, version))
                                .status())
                .isEqualTo(200);

        ApiResponse changed =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2500.00\",\"requireDeposit\":true}");

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.stringField("transactionId"))
                .isEqualTo(first.stringField("transactionId"));
        assertThat(changed.body()).contains("\"recordedTransaction\":true");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2600.0000");
        assertThat(accountBalance(household.owner(), northbank)).isEqualByComparingTo("100.0000");
    }

    /**
     * 0.9.2 review: *Change the amount received* on a paycheck linked to a deposit it did not
     * record. The clients send the same {@code transactionId} back with the amount: the link stays,
     * the paycheck's figure changes, and no money moves.
     */
    @Test
    void changing_the_amount_of_a_linked_paycheck_keeps_its_link_and_moves_no_money() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID typed = createTransaction(household.owner(), riverbank, PAY_DATE, "2620.00", null);
        receive(household.owner(), wages, "{\"transactionId\":\"%s\"}".formatted(typed));

        ApiResponse changed =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2600.00\",\"transactionId\":\"%s\",\"requireDeposit\":true}"
                                .formatted(typed));

        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(changed.stringField("transactionId")).isEqualTo(typed.toString());
        assertThat(changed.body()).contains("\"recordedTransaction\":false");
        assertThat(changed.stringField("receivedAmount")).isEqualTo("2600.0000");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("2720.0000");

        // Without the transaction it would be a receipt with no deposit: refused, link kept.
        ApiResponse bare =
                receive(
                        household.owner(),
                        wages,
                        "{\"receivedAmount\":\"2610.00\",\"requireDeposit\":true}");
        assertThat(bare.status()).isEqualTo(422);
        assertThat(bare.stringField("code")).isEqualTo("paycheck-needs-deposit");
    }

    // ------------------------------------------------------------------------------- linking

    @Test
    void a_deposit_a_paycheck_recorded_cannot_be_attached_to_anything_else() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID deposit =
                UUID.fromString(
                        receive(household.owner(), wages, "{\"recordDeposit\":true}")
                                .stringField("transactionId"));
        ApiClient owner = household.owner();
        UUID goal =
                UUID.fromString(
                        owner.post("/api/goals", "{\"name\":\"Fund\",\"targetAmount\":\"6000\"}")
                                .stringField("id"));
        UUID card = createDebt(owner, "Visa", "500.00", "20.0", "25.00", null);
        ApiResponse envelope =
                owner.post(
                        "/api/envelopes",
                        "{\"name\":\"Groceries\",\"period\":\"2026-08\",\"amount\":\"400.00\"}");
        String envelopeId = envelope.stringField("id");

        List<ApiResponse> refusals =
                List.of(
                        owner.post(
                                "/api/goals/" + goal + "/contributions",
                                "{\"amount\":\"80.00\",\"date\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(
                                                java.time.LocalDate.now(java.time.ZoneOffset.UTC),
                                                deposit)),
                        owner.post(
                                "/api/debts/" + card + "/payments",
                                "{\"amount\":\"50.00\",\"paidDate\":\"%s\",\"transactionId\":\"%s\"}"
                                        .formatted(
                                                java.time.LocalDate.now(java.time.ZoneOffset.UTC),
                                                deposit)),
                        owner.post(
                                "/api/envelopes/" + envelopeId + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(deposit)));

        for (ApiResponse refused : refusals) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("transaction-recorded-by-income");
        }
        assertThat(count("goal_contributions")).isZero();
        assertThat(count("debt_payments")).isZero();
    }

    // ------------------------------------------------------------------------------- csrf

    @Test
    void a_session_request_without_a_csrf_token_is_refused_on_put_and_delete() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        ApiClient noToken = household.owner().withoutCsrfToken();

        ApiResponse put =
                noToken.put("/api/income/" + wages + PAYCHECK, "{\"recordDeposit\":true}");
        ApiResponse delete = noToken.delete("/api/income/" + wages + PAYCHECK);

        assertThat(put.status()).isEqualTo(403);
        assertThat(put.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(delete.status()).isEqualTo(403);
        assertThat(delete.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(count("transactions")).isZero();
    }

    // ------------------------------------------------------------------------------- imports

    @Test
    void undo_after_same_one_is_refused_because_the_bank_has_matched_the_deposit() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", "2211");
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        UUID deposit =
                UUID.fromString(
                        receive(household.owner(), wages, "{\"recordDeposit\":true}")
                                .stringField("transactionId"));
        jdbc.update("UPDATE transactions SET date = DATE '2026-08-20' WHERE id = ?", deposit);
        byte[] file =
                utf8("Date,Payee,Reference,Amount\n21/08/2026,NORTHWIND PAYROLL,R1,2620.00\n");
        ApiResponse previewed = preview(household.owner(), riverbank, "CSV", file, CSV_OPTIONS);
        ApiResponse committed =
                commit(
                        household.owner(),
                        riverbank,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        JSON.readTree(previewed.body()).get("previewDigest").asString(),
                        "\"answers\":[{\"row\":2,\"sameOne\":\"SAME\"}]");
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(count("import_adoptions")).isEqualTo(1);
        UUID batch = UUID.fromString(committed.stringField("id"));

        // The statement has matched the deposit, so undoing the paycheck may not delete it.
        ApiResponse refused = household.owner().delete("/api/income/" + wages + PAYCHECK);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("income-deposit-linked");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(count("income_receipts")).isEqualTo(1);
        assertThat(count("import_adoptions")).isEqualTo(1);
        assertThat(batch).isNotNull();
    }

    // ------------------------------------------------------------------------------- trigger

    @Test
    void a_recorded_deposit_deleted_under_the_receipt_releases_it_rather_than_failing() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"recordDeposit\":true}");

        // The account's removal path: the row goes without the service saying anything to the
        // receipt, exactly as a cascade or a bulk delete would.
        jdbc.update("DELETE FROM transactions");
        jdbc.update("DELETE FROM accounts WHERE id = ?", riverbank);

        var row =
                jdbc.queryForMap(
                        "SELECT transaction_id, recorded_transaction FROM income_receipts");
        assertThat(row.get("transaction_id")).isNull();
        assertThat(row.get("recorded_transaction")).isEqualTo(false);
    }

    @Test
    void undoing_an_import_that_wrote_a_recorded_deposit_releases_the_receipt() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", "2211");
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{}");
        byte[] file =
                utf8("Date,Payee,Reference,Amount\n21/08/2026,NORTHWIND PAYROLL,R1,2620.00\n");
        ApiResponse committed =
                previewThenCommit(household.owner(), riverbank, "CSV", file, CSV_OPTIONS);
        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        UUID imported = jdbc.queryForObject("SELECT id FROM transactions", UUID.class);
        // As if the receipt had recorded the row the batch wrote: the worst case for the check.
        jdbc.update(
                "UPDATE income_receipts SET transaction_id = ?, recorded_transaction = true",
                imported);

        ApiResponse undone =
                household
                        .owner()
                        .delete("/api/imports/" + UUID.fromString(committed.stringField("id")));

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        var row =
                jdbc.queryForMap(
                        "SELECT transaction_id, recorded_transaction FROM income_receipts");
        assertThat(row.get("transaction_id")).isNull();
        assertThat(row.get("recorded_transaction")).isEqualTo(false);
    }

    // ------------------------------------------------------------------------------- races

    @Test
    void a_put_racing_an_undo_leaves_the_receipt_and_its_deposit_together_or_neither()
            throws Exception {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID wages = income(household.owner(), "Northwind", "2620.00", riverbank);
        receive(household.owner(), wages, "{\"recordDeposit\":true}");

        for (int round = 0; round < 3; round++) {
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<ApiResponse> put =
                    pool.submit(
                            () -> {
                                start.await();
                                return receive(
                                        household.owner(),
                                        wages,
                                        "{\"receivedAmount\":\"2500.00\",\"recordDeposit\":true}");
                            });
            Future<ApiResponse> undo =
                    pool.submit(
                            () -> {
                                start.await();
                                return household.member().delete("/api/income/" + wages + PAYCHECK);
                            });
            start.countDown();
            assertThat(put.get(60, TimeUnit.SECONDS).status()).isIn(200, 404, 409);
            assertThat(undo.get(60, TimeUnit.SECONDS).status()).isIn(204, 404);
            pool.shutdown();

            assertThat(count("transactions")).isEqualTo(count("income_receipts"));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM income_receipts r JOIN transactions t"
                                            + " ON t.id = r.transaction_id WHERE r.recorded_transaction",
                                    Long.class))
                    .isEqualTo(count("income_receipts"));
            // Put it back for the next round.
            receive(household.owner(), wages, "{\"recordDeposit\":true}");
            assertThat(count("transactions")).isEqualTo(1);
        }
    }

    // ------------------------------------------------------------------------------- helpers

    private UUID income(ApiClient client, String name, String amount, UUID accountId) {
        ApiResponse created =
                client.post(
                        "/api/income",
                        """
                        {"name":"%s","amount":"%s","schedule":%s,"accountId":%s}
                        """
                                .formatted(
                                        name,
                                        amount,
                                        MONTHLY_28,
                                        accountId == null ? "null" : "\"" + accountId + "\""));
        if (created.status() != 201) {
            throw new AssertionError("could not create an income source: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private long versionOfTransaction(UUID transactionId) {
        return jdbc.queryForObject(
                "SELECT version FROM transactions WHERE id = ?", Long.class, transactionId);
    }

    private static ApiResponse pair(ApiClient client, UUID transactionId, UUID withTransactionId) {
        return client.post(
                "/api/transactions/" + transactionId + "/pair",
                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                        .formatted(
                                withTransactionId,
                                client.get("/api/transactions/" + transactionId)
                                        .numberField("version"),
                                client.get("/api/transactions/" + withTransactionId)
                                        .numberField("version")));
    }

    private static ApiResponse receive(ApiClient client, UUID sourceId, String body) {
        return client.put("/api/income/" + sourceId + PAYCHECK, body);
    }
}
