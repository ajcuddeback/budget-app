package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("13.6000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("5.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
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
    void deleting_an_entry_put_in_an_envelope_leaves_the_transactions_balance() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID shop = createTransaction(household.owner(), current, "2026-08-03", "-20.00", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        String entry =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + groceries + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(shop))
                        .stringField("id");

        ApiResponse deleted =
                household.owner().delete("/api/envelopes/" + groceries + "/entries/" + entry);

        assertThat(deleted.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("80.00");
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
        assertThat(accountBalance(household.owner(), dollars)).isEqualByComparingTo("100.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("20.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
    }

    @Test
    void marking_a_bill_paid_from_an_account_due_again_puts_the_balance_back() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        paidFrom(household.owner(), rent, current);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("20.00");

        ApiResponse due =
                household
                        .owner()
                        .put(
                                "/api/bills/" + rent + "/occurrences/" + RENT_DUE,
                                "{\"status\":\"DUE\"}");

        assertThat(due.status()).as(due.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.00");
    }

    @Test
    void skipping_a_bill_paid_from_an_account_deletes_its_transaction_and_puts_the_balance_back() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        String recorded = paidFrom(household.owner(), rent, current).stringField("transactionId");

        ApiResponse skipped =
                household
                        .owner()
                        .put(
                                "/api/bills/" + rent + "/occurrences/" + RENT_DUE,
                                "{\"status\":\"SKIPPED\"}");

        assertThat(skipped.status()).as(skipped.body()).isEqualTo(200);
        assertThat(household.owner().get("/api/transactions/" + recorded).status()).isEqualTo(404);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.00");
    }

    @Test
    void un_paying_a_bill_merely_linked_to_a_charge_leaves_the_charges_balance() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID charge = createTransaction(household.owner(), current, RENT_DUE, "-80.00", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        String path = "/api/bills/" + rent + "/occurrences/" + RENT_DUE;
        ApiResponse linked =
                household
                        .owner()
                        .put(
                                path,
                                "{\"status\":\"PAID\",\"transactionId\":\"%s\"}".formatted(charge));
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"recordedTransaction\":false");

        household.owner().put(path, "{\"status\":\"DUE\"}");

        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("20.00");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("20.0000");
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

    @Test
    void a_row_a_bill_payment_recorded_or_is_linked_to_cannot_be_paired_into_a_transfer() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID card = createAccount(household.owner(), "Card", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        UUID recorded = transactionOf(paidFrom(household.owner(), rent, current));
        UUID linked = createTransaction(household.owner(), current, "2099-03-15", "-30.00", null);
        UUID power = bill(household.owner(), "Power", "30.00", null);
        household
                .owner()
                .put("/api/bills/" + power + "/occurrences/" + RENT_DUE, "{\"status\":\"PAID\"}");
        // As a check-in's charge links one.
        jdbc.update(
                "UPDATE bill_occurrences SET transaction_id = ? WHERE bill_id = ?", linked, power);

        for (Map.Entry<UUID, String> row : Map.of(recorded, "80.00", linked, "30.00").entrySet()) {
            UUID paysABill = row.getKey();
            UUID arriving =
                    createTransaction(household.owner(), card, "2099-03-15", row.getValue(), null);

            ApiResponse refused = pair(household.owner(), paysABill, arriving);

            assertThat(refused.status()).isEqualTo(409);
            assertThat(refused.body()).contains("transfer-leg-pays-bill");
            assertThat(household.owner().get("/api/transactions/" + paysABill).body())
                    .contains("\"transferGroupId\":null");
        }
    }

    @Test
    void a_payment_whose_transaction_is_half_of_a_transfer_is_refused_rather_than_paid_twice() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID current = createAccount(owner, "Current", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID card = createAccount(owner, "Card", null);
        UUID rent = bill(owner, "Rent", "80.00", null);
        String path = "/api/bills/" + rent + "/occurrences/" + RENT_DUE;
        UUID recorded = transactionOf(paidFrom(owner, rent, current));
        UUID arriving = createTransaction(owner, card, "2099-03-15", "80.00", null);
        // Written directly, since pairing refuses it: the state a payment must still be safe in.
        jdbc.update(
                "UPDATE transactions SET transfer_group_id = ?, category_id = NULL,"
                        + " payee_id = NULL WHERE id IN (?, ?)",
                UUID.randomUUID(),
                recorded,
                arriving);

        ApiResponse moved = paidFrom(owner, rent, savings);
        assertThat(moved.status()).isEqualTo(409);
        assertThat(moved.body()).contains("bill-payment-linked");
        ApiResponse restated = owner.put(path, "{\"status\":\"PAID\",\"actualAmount\":\"85.00\"}");
        assertThat(restated.status()).isEqualTo(409);
        assertThat(restated.body()).contains("bill-payment-linked");
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo("100.0000");
        assertThat(owner.get("/api/transactions/" + recorded).stringField("amount"))
                .isEqualTo("-80.0000");

        ApiResponse unpaid = owner.put(path, "{\"status\":\"DUE\"}");
        assertThat(unpaid.status()).isEqualTo(200);
        assertThat(unpaid.body()).contains("\"transactionId\":null");
        assertThat(owner.get("/api/transactions/" + recorded).status())
                .as("un-paying only unlinks a transfer half; the transfer stays whole")
                .isEqualTo(200);
        assertThat(accountBalance(owner, card)).isEqualByComparingTo("180.0000");
    }

    @Test
    void a_transaction_a_bill_payment_recorded_cannot_be_put_in_an_envelope() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        UUID recorded = transactionOf(paidFrom(household.owner(), rent, current));
        UUID groceries = envelope(household.owner(), "Groceries", null);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + groceries + "/entries",
                                "{\"transactionId\":\"%s\"}".formatted(recorded));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("transaction-recorded-by-bill");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("0.0000");
    }

    @Test
    void a_viewer_cannot_mark_a_bill_paid_from_an_account() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);

        assertThat(paidFrom(household.viewer(), rent, current).status()).isEqualTo(403);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_viewer_cannot_record_a_transaction_into_an_envelope() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);

        assertThat(intoEnvelope(household.viewer(), current, groceries).status()).isEqualTo(403);
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
        assertThat(spentIn(household.owner(), groceries)).isEqualTo("0.0000");
    }

    /** ADR-0018: the phone's transport records the same things and is refused the same way. */
    @Test
    void each_write_works_the_same_with_a_bearer_token() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = envelope(household.owner(), "Groceries", null);
        UUID rent = bill(household.owner(), "Rent", "80.00", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        assertThat(paidWith(viewersPhone, groceries, "5.00", current).status()).isEqualTo(403);
        assertThat(paidFrom(viewersPhone, rent, current).status()).isEqualTo(403);
        assertThat(intoEnvelope(viewersPhone, current, groceries).status()).isEqualTo(403);
        assertThat(accountBalance(phone, current)).isEqualByComparingTo("100.0000");

        assertThat(paidWith(phone, groceries, "5.00", current).status()).isEqualTo(201);
        ApiResponse paid = paidFrom(phone, rent, current);
        assertThat(paid.status()).isEqualTo(200);
        assertThat(paid.body()).contains("\"recordedTransaction\":true");
        assertThat(intoEnvelope(phone, current, groceries).status()).isEqualTo(201);
        assertThat(accountBalance(phone, current)).isEqualByComparingTo("-27.0000");
        assertThat(spentIn(phone, groceries)).isEqualTo("47.0000");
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
        assertThat(accountBalance(household.owner(), current)).isEqualByComparingTo("100.0000");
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

    private static UUID transactionOf(ApiResponse paid) {
        if (paid.status() != 200) {
            throw new AssertionError("could not mark the bill paid: " + paid.body());
        }
        return UUID.fromString(paid.stringField("transactionId"));
    }

    private static ApiResponse intoEnvelope(ApiClient client, UUID accountId, UUID envelopeId) {
        return client.post(
                "/api/transactions",
                """
                {"accountId":"%s","date":"2026-08-03","amount":"-42.00","envelopeId":"%s"}
                """
                        .formatted(accountId, envelopeId));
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

    private static String spentIn(ApiClient client, UUID envelopeId) {
        return client.get("/api/envelopes/" + envelopeId).stringField("spent");
    }
}
