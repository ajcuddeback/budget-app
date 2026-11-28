package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * One action records a real payment once, in both places (ADR-0045, docs/features/money-flow.md).
 *
 * <p>"Paid with" on an envelope entry, "Paid from" on a bill payment and "Envelope" on a new
 * transaction each write two linked rows in one save. The cases are the ones that would leave the
 * plan and the account disagreeing: half a pair written, half a pair deleted, an edit on one side
 * that the other never heard about, a transaction deleted that the plan item never wrote.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PaidFromIT extends ApiTestBase {

    private static final String AUGUST = "2026-08";
    private static final String RENT_DUE = "2099-03-15";

    // ------------------------------------------------------------------------------- envelopes

    @Test
    void paid_with_records_the_entry_and_a_spending_transaction_in_that_account() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceriesCategory = seededCategoryId("Groceries");
        UUID groceries = envelope(household.owner(), "Groceries", groceriesCategory);

        ApiResponse logged = paidWith(household.owner(), groceries, "86.40", current);

        assertThat(logged.status()).isEqualTo(201);
        assertThat(logged.stringField("source")).isEqualTo("SYNCED");
        assertThat(logged.stringField("paidFromAccountId")).isEqualTo(current.toString());
        assertThat(logged.stringField("paidFromAccountName")).isEqualTo("Current");
        assertThat(logged.body()).contains("\"recordedTransaction\":true");

        ApiResponse transaction =
                household.owner().get("/api/transactions/" + logged.stringField("transactionId"));
        assertThat(transaction.stringField("amount")).isEqualTo("-86.4000");
        assertThat(transaction.stringField("payeeName")).isEqualTo("Greenfield Market");
        assertThat(transaction.stringField("categoryId"))
                .as("the category comes from the envelope")
                .isEqualTo(groceriesCategory.toString());
        assertThat(transaction.stringField("envelopeId")).isEqualTo(groceries.toString());
        assertThat(balanceOf(household.owner(), current)).isEqualTo("13.6000");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("86.4000");
    }

    @Test
    void an_entry_with_no_account_is_recorded_alone_as_before() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);

        ApiResponse logged =
                household
                        .owner()
                        .post("/api/envelopes/" + groceries + "/entries", "{\"amount\":\"12.50\"}");

        assertThat(logged.status()).isEqualTo(201);
        assertThat(logged.stringField("source")).isEqualTo("MANUAL");
        assertThat(logged.body())
                .contains("\"transactionId\":null")
                .contains("\"paidFromAccountId\":null")
                .contains("\"recordedTransaction\":false");
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
    }

    @Test
    void
            correcting_the_entry_moves_its_transaction_and_correcting_the_transaction_moves_the_entry() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        ApiResponse logged = paidWith(household.owner(), groceries, "86.40", current);
        String entryPath = "/api/envelopes/" + groceries + "/entries/" + logged.stringField("id");
        String transactionPath = "/api/transactions/" + logged.stringField("transactionId");

        ApiResponse corrected =
                household
                        .owner()
                        .patch(
                                entryPath,
                                "{\"amount\":\"90.00\",\"date\":\"2026-08-04\",\"version\":%d}"
                                        .formatted(logged.numberField("version")));
        assertThat(corrected.status()).isEqualTo(200);
        ApiResponse transaction = household.owner().get(transactionPath);
        assertThat(transaction.stringField("amount")).isEqualTo("-90.0000");
        assertThat(transaction.stringField("date")).isEqualTo("2026-08-04");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                transactionPath,
                                "{\"amount\":\"-95.00\",\"version\":%d}"
                                        .formatted(transaction.numberField("version")));
        assertThat(edited.status()).isEqualTo(200);
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("95.0000");
        assertThat(balanceOf(household.owner(), current)).isEqualTo("5.0000");
    }

    @Test
    void a_paid_with_transaction_cannot_be_turned_into_money_arriving() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        ApiResponse logged = paidWith(household.owner(), groceries, "86.40", current);
        String transactionPath = "/api/transactions/" + logged.stringField("transactionId");
        long version = household.owner().get(transactionPath).numberField("version");

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                transactionPath,
                                "{\"amount\":\"86.40\",\"version\":%d}".formatted(version));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(household.owner().get(transactionPath).stringField("amount"))
                .isEqualTo("-86.4000");
    }

    @Test
    void deleting_a_paid_with_entry_deletes_its_transaction() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        ApiResponse logged = paidWith(household.owner(), groceries, "86.40", current);

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/envelopes/"
                                                + groceries
                                                + "/entries/"
                                                + logged.stringField("id"))
                                .status())
                .isEqualTo(204);

        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + logged.stringField("transactionId"))
                                .status())
                .isEqualTo(404);
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
    }

    @Test
    void deleting_a_paid_with_transaction_deletes_its_entry() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        ApiResponse logged = paidWith(household.owner(), groceries, "86.40", current);

        assertThat(
                        household
                                .owner()
                                .delete("/api/transactions/" + logged.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        assertThat(spentIn(household.owner(), groceries)).isEqualTo("0.0000");
        assertThat(household.owner().get("/api/envelopes/" + groceries + "/entries").body())
                .doesNotContain(logged.stringField("id"));
    }

    @Test
    void deleting_an_entry_that_was_put_in_the_envelope_leaves_the_transaction() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID shop = createTransaction(household.owner(), current, "2026-08-03", "-20.00", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        ApiResponse filed =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + groceries + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(shop));
        assertThat(filed.body()).contains("\"recordedTransaction\":false");
        assertThat(filed.stringField("paidFromAccountName")).isEqualTo("Current");

        household
                .owner()
                .delete("/api/envelopes/" + groceries + "/entries/" + filed.stringField("id"));

        ApiResponse transaction = household.owner().get("/api/transactions/" + shop);
        assertThat(transaction.status()).isEqualTo(200);
        assertThat(transaction.body()).contains("\"envelope\":null");
    }

    @Test
    void an_account_in_another_currency_is_refused_and_nothing_is_written() {
        Household household = seedHousehold();
        UUID dollars = account(household.owner(), "Travel card", "USD");
        UUID groceries = envelope(household.owner(), "Groceries", null);

        ApiResponse refused = paidWith(household.owner(), groceries, "86.40", dollars);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("paidFromAccountId").contains("currency-mismatch");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("0.0000");
        assertThat(balanceOf(household.owner(), dollars)).isEqualTo("100.0000");
    }

    @Test
    void another_households_account_is_not_found_and_an_archived_one_is_refused() {
        Household household = seedHousehold();
        UUID groceries = envelope(household.owner(), "Groceries", null);
        UUID closed = createAccount(household.owner(), "Closed", null);
        household.owner().post("/api/accounts/" + closed + "/archive", "");

        assertThat(paidWith(household.owner(), groceries, "5.00", UUID.randomUUID()).status())
                .isEqualTo(404);
        ApiResponse archived = paidWith(household.owner(), groceries, "5.00", closed);
        assertThat(archived.status()).isEqualTo(409);
        assertThat(archived.body()).contains("account-archived");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("0.0000");
    }

    @Test
    void an_account_and_a_transaction_together_are_refused() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID shop = createTransaction(household.owner(), current, "2026-08-03", "-20.00", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + groceries + "/entries",
                                "{\"transactionId\":\"%s\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(shop, current));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("paidFromAccountId");
    }

    @Test
    void a_viewer_cannot_log_spending_paid_with_an_account() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);

        assertThat(paidWith(household.viewer(), groceries, "5.00", current).status())
                .isEqualTo(403);
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
    }

    // ----------------------------------------------------------------------------------- bills

    @Test
    void paid_from_records_the_payment_and_a_spending_transaction_linked_to_it() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID housing = seededCategoryId("Home");
        UUID rent = bill(household.owner(), "Rent", "80.00", housing);

        ApiResponse paid = paidFrom(household.owner(), rent, current);

        assertThat(paid.status()).isEqualTo(200);
        assertThat(paid.stringField("status")).isEqualTo("PAID");
        assertThat(paid.stringField("paidFromAccountName")).isEqualTo("Current");
        assertThat(paid.body()).contains("\"recordedTransaction\":true");
        ApiResponse transaction =
                household.owner().get("/api/transactions/" + paid.stringField("transactionId"));
        assertThat(transaction.stringField("amount")).isEqualTo("-80.0000");
        assertThat(transaction.stringField("payeeName")).isEqualTo("Rent");
        assertThat(transaction.stringField("categoryId")).isEqualTo(housing.toString());
        assertThat(transaction.stringField("billId")).isEqualTo(rent.toString());
        assertThat(balanceOf(household.owner(), current)).isEqualTo("20.0000");
    }

    @Test
    void un_paying_or_forgetting_a_payment_deletes_the_transaction_it_recorded() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        String path = "/api/bills/" + rent + "/occurrences/" + RENT_DUE;

        ApiResponse paid = paidFrom(household.owner(), rent, current);
        ApiResponse unpaid = household.owner().put(path, "{\"status\":\"DUE\"}");
        assertThat(unpaid.body()).contains("\"transactionId\":null");
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + paid.stringField("transactionId"))
                                .status())
                .isEqualTo(404);

        ApiResponse again = paidFrom(household.owner(), rent, current);
        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + again.stringField("transactionId"))
                                .status())
                .isEqualTo(404);
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
    }

    @Test
    void un_paying_never_deletes_a_transaction_the_payment_was_merely_linked_to() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID charge = createTransaction(household.owner(), current, "2099-03-15", "-80.00", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        household
                .owner()
                .put("/api/bills/" + rent + "/occurrences/" + RENT_DUE, "{\"status\":\"PAID\"}");
        // As a check-in's charge links one: the payment points at a transaction it did not write.
        jdbc.update(
                "UPDATE bill_occurrences SET transaction_id = ? WHERE bill_id = ?", charge, rent);

        household.owner().delete("/api/bills/" + rent + "/occurrences/" + RENT_DUE);

        assertThat(household.owner().get("/api/transactions/" + charge).status()).isEqualTo(200);
    }

    @Test
    void restating_a_payment_with_no_account_keeps_its_transaction_in_step() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        ApiResponse paid = paidFrom(household.owner(), rent, current);

        // What an older phone sends: the payment, with no idea that an account exists.
        ApiResponse restated =
                household
                        .owner()
                        .put(
                                "/api/bills/" + rent + "/occurrences/" + RENT_DUE,
                                "{\"status\":\"PAID\",\"actualAmount\":\"85.00\"}");

        assertThat(restated.stringField("transactionId"))
                .isEqualTo(paid.stringField("transactionId"));
        assertThat(
                        household
                                .owner()
                                .get("/api/transactions/" + paid.stringField("transactionId"))
                                .stringField("amount"))
                .isEqualTo("-85.0000");
    }

    @Test
    void paying_from_another_account_moves_the_transaction_there() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        paidFrom(household.owner(), rent, current);

        ApiResponse moved = paidFrom(household.owner(), rent, savings);

        assertThat(moved.stringField("paidFromAccountName")).isEqualTo("Savings");
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
        assertThat(balanceOf(household.owner(), savings)).isEqualTo("20.0000");
    }

    @Test
    void deleting_the_transaction_leaves_the_bill_paid_and_no_longer_linked() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        ApiResponse paid = paidFrom(household.owner(), rent, current);

        household.owner().delete("/api/transactions/" + paid.stringField("transactionId"));

        ApiResponse read = household.owner().get("/api/bills/" + rent + "?period=2099-03");
        assertThat(read.body())
                .contains("\"status\":\"PAID\"")
                .contains("\"transactionId\":null")
                .contains("\"recordedTransaction\":false");
    }

    @Test
    void paid_from_belongs_to_a_payment_and_to_an_account_in_the_bills_currency() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID dollars = account(household.owner(), "Travel card", "USD");
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        String path = "/api/bills/" + rent + "/occurrences/" + RENT_DUE;

        ApiResponse skipped =
                household
                        .owner()
                        .put(
                                path,
                                "{\"status\":\"SKIPPED\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(current));
        assertThat(skipped.status()).isEqualTo(400);

        ApiResponse foreign = paidFrom(household.owner(), rent, dollars);
        assertThat(foreign.status()).isEqualTo(400);
        assertThat(foreign.body()).contains("currency-mismatch");
        assertThat(household.owner().get("/api/bills/" + rent + "?period=2099-03").body())
                .as("the payment was not recorded either")
                .doesNotContain("\"status\":\"PAID\"");
    }

    // ---------------------------------------------------------------------------- transactions

    @Test
    void recording_a_transaction_in_an_envelope_writes_both_and_shows_the_chip() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"2026-08-03","amount":"-42.00",
                                 "payeeName":"Greenfield Market","envelopeId":"%s"}
                                """
                                        .formatted(current, groceries));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("envelopeId")).isEqualTo(groceries.toString());
        assertThat(created.body()).contains("\"name\":\"Groceries\"").contains("\"bill\":null");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("42.0000");
        assertThat(household.owner().get("/api/envelopes/" + groceries + "/entries").body())
                .contains("Greenfield Market")
                .contains("\"recordedTransaction\":false");
    }

    @Test
    void an_envelope_that_cannot_take_it_leaves_no_transaction_behind() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        household.owner().post("/api/envelopes/" + groceries + "/archive", "");

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/transactions",
                                """
                                {"accountId":"%s","date":"2026-08-03","amount":"-42.00",
                                 "envelopeId":"%s"}
                                """
                                        .formatted(current, groceries));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("envelope-archived");
        assertThat(balanceOf(household.owner(), current)).isEqualTo("100.0000");
    }

    // ------------------------------------------------------------------------------- fixtures

    private UUID envelope(ApiClient client, String name, UUID categoryId) {
        ApiResponse created =
                client.post(
                        "/api/envelopes",
                        """
                        {"name":"%s","period":"%s","amount":"400.00","categoryId":%s}
                        """
                                .formatted(
                                        name,
                                        AUGUST,
                                        categoryId == null ? "null" : "\"" + categoryId + "\""));
        if (created.status() != 201) {
            throw new AssertionError("could not create an envelope: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private ApiResponse paidWith(ApiClient client, UUID envelopeId, String amount, UUID accountId) {
        return client.post(
                "/api/envelopes/" + envelopeId + "/entries",
                """
                {"amount":"%s","date":"2026-08-03","payeeName":"Greenfield Market",
                 "paidFromAccountId":"%s"}
                """
                        .formatted(amount, accountId));
    }

    private UUID bill(ApiClient client, String name, String amount, UUID categoryId) {
        ApiResponse created =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s","categoryId":%s,
                         "schedule":{"kind":"MONTHLY","dayOfMonth":15}}
                        """
                                .formatted(
                                        name,
                                        amount,
                                        categoryId == null ? "null" : "\"" + categoryId + "\""));
        if (created.status() != 201) {
            throw new AssertionError("could not create a bill: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private ApiResponse paidFrom(ApiClient client, UUID billId, UUID accountId) {
        return client.put(
                "/api/bills/" + billId + "/occurrences/" + RENT_DUE,
                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(accountId));
    }

    private UUID account(ApiClient client, String name, String currency) {
        ApiResponse created =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CHECKING","currency":"%s","openingBalance":"100.0000"}
                        """
                                .formatted(name, currency));
        if (created.status() != 201) {
            throw new AssertionError("could not create an account: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private static String balanceOf(ApiClient client, UUID accountId) {
        return client.get("/api/accounts/" + accountId).stringField("balance");
    }

    private static String spentIn(ApiClient client, UUID envelopeId) {
        return client.get("/api/envelopes/" + envelopeId).stringField("spent");
    }
}
