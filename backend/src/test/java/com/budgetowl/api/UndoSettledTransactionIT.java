package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Undoing a plan item never deletes a transaction the bank has spoken for (#92), and a one-time
 * item that was settled cannot move its date (#104).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UndoSettledTransactionIT extends PlannerTestBase {

    private static final YearMonth MONTH = NOW.plusMonths(2);
    private static final String DATE = MONTH.atDay(9).toString();
    private static final String ONE_TIME =
            "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"" + DATE + "\"}";
    private static final String CODE_BILL = "bill-payment-transaction-linked";

    @Test
    void undoing_a_reconciled_bill_payment_is_a_409_and_the_balance_stays() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill = bill(owner, "Rent", "100.00", "{\"kind\":\"MONTHLY\",\"dayOfMonth\":9}");
        pay(owner, bill, MONTH.atDay(9).toString(), checking);
        String paidBalance = balanceOf(owner, checking);
        jdbc.update("UPDATE transactions SET status = 'RECONCILED'");

        ApiResponse undone = owner.delete("/api/bills/" + bill + "/occurrences/" + MONTH.atDay(9));

        assertThat(undone.status()).as(undone.body()).isEqualTo(409);
        assertThat(undone.body()).contains(CODE_BILL);
        assertThat(balanceOf(owner, checking)).isEqualTo(paidBalance);
    }

    @Test
    void undoing_a_bank_matched_bill_payment_is_a_409_and_the_balance_stays() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill = bill(owner, "Rent", "100.00", "{\"kind\":\"MONTHLY\",\"dayOfMonth\":9}");
        pay(owner, bill, MONTH.atDay(9).toString(), checking);
        String paidBalance = balanceOf(owner, checking);
        jdbc.update("UPDATE transactions SET external_id = 'bank-line-1'");

        ApiResponse undone = owner.delete("/api/bills/" + bill + "/occurrences/" + MONTH.atDay(9));

        assertThat(undone.status()).as(undone.body()).isEqualTo(409);
        assertThat(undone.body()).contains(CODE_BILL);
        assertThat(balanceOf(owner, checking)).isEqualTo(paidBalance);
        // Once the bank's word is gone, the same undo works and puts the balance back.
        jdbc.update("UPDATE transactions SET external_id = NULL");
        assertThat(owner.delete("/api/bills/" + bill + "/occurrences/" + MONTH.atDay(9)).status())
                .isEqualTo(204);
    }

    @Test
    void undoing_a_matched_one_time_bill_is_a_409_and_the_balance_stays() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill = bill(owner, "Registration", "180.00", ONE_TIME);
        pay(owner, bill, DATE, checking);
        String paidBalance = balanceOf(owner, checking);
        jdbc.update("UPDATE transactions SET external_id = 'bank-line-2'");

        ApiResponse undone = owner.delete("/api/bills/" + bill + "/occurrences/" + DATE);

        assertThat(undone.status()).as(undone.body()).isEqualTo(409);
        assertThat(undone.body()).contains(CODE_BILL);
        assertThat(balanceOf(owner, checking)).isEqualTo(paidBalance);
    }

    @Test
    void removing_a_reconciled_envelope_spend_is_a_409_and_the_balance_stays() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID groceries = envelope(owner, "Groceries", NOW.toString(), "400.00");
        ApiResponse logged =
                owner.post(
                        "/api/envelopes/" + groceries + "/entries",
                        "{\"amount\":\"60.00\",\"date\":\"%s\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(NOW.atDay(1), checking));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        String entry = logged.stringField("id");
        String spentBalance = balanceOf(owner, checking);

        jdbc.update("UPDATE transactions SET status = 'RECONCILED'");
        ApiResponse reconciled = owner.delete("/api/envelopes/" + groceries + "/entries/" + entry);
        assertThat(reconciled.status()).as(reconciled.body()).isEqualTo(409);
        assertThat(reconciled.body()).contains("envelope-entry-transaction-linked");

        jdbc.update("UPDATE transactions SET status = 'CLEARED', external_id = 'bank-line-3'");
        ApiResponse matched = owner.delete("/api/envelopes/" + groceries + "/entries/" + entry);
        assertThat(matched.status()).isEqualTo(409);
        assertThat(balanceOf(owner, checking)).isEqualTo(spentBalance);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelope_entries", Long.class))
                .as("the entry is still there too")
                .isEqualTo(1L);
    }

    @Test
    void a_received_one_time_income_cannot_move_its_date_until_undone() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bonus =
                created(
                        owner.post(
                                "/api/income",
                                "{\"name\":\"Bonus\",\"amount\":\"500.00\",\"schedule\":%s,\"accountId\":\"%s\"}"
                                        .formatted(ONE_TIME, checking)),
                        "income");
        owner.put("/api/income/" + bonus + "/paychecks/" + DATE, "{\"recordDeposit\":true}");
        String moved = "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"" + MONTH.atDay(20) + "\"}";

        ApiResponse refused = move(owner, "/api/income/" + bonus, moved);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.body()).contains("one-time-already-settled");
        owner.delete("/api/income/" + bonus + "/paychecks/" + DATE);
        assertThat(move(owner, "/api/income/" + bonus, moved).status()).isEqualTo(200);
    }

    @Test
    void a_paid_one_time_bill_cannot_move_its_date_until_undone() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID bill = bill(owner, "Registration", "180.00", ONE_TIME);
        owner.put("/api/bills/" + bill + "/occurrences/" + DATE, "{\"status\":\"PAID\"}");
        String moved = "{\"kind\":\"ONE_TIME\",\"anchorDate\":\"" + MONTH.atDay(20) + "\"}";

        ApiResponse refused = move(owner, "/api/bills/" + bill, moved);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.body()).contains("one-time-already-settled");
        owner.delete("/api/bills/" + bill + "/occurrences/" + DATE);
        assertThat(move(owner, "/api/bills/" + bill, moved).status()).isEqualTo(200);
    }

    @Test
    void a_source_that_was_hourly_and_is_now_fixed_can_become_one_time() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID gig =
                created(
                        owner.post(
                                "/api/income",
                                "{\"name\":\"Gig\",\"payKind\":\"HOURLY\",\"hourlyRate\":\"20\","
                                        + "\"minHours\":\"5\",\"maxHours\":\"10\","
                                        + "\"schedule\":{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"FRIDAY\"}}"),
                        "income");
        String today = NOW.atDay(1).toString();
        ApiResponse fixed =
                owner.patch(
                        "/api/income/" + gig,
                        "{\"version\":%d,\"payKind\":\"FIXED\",\"amount\":\"300.00\",\"effectiveFrom\":\"%s\"}"
                                .formatted(version(owner, "/api/income/" + gig), today));
        assertThat(fixed.status()).as(fixed.body()).isEqualTo(200);

        ApiResponse oneTime =
                owner.patch(
                        "/api/income/" + gig,
                        "{\"version\":%d,\"schedule\":%s}"
                                .formatted(version(owner, "/api/income/" + gig), ONE_TIME));

        assertThat(oneTime.status()).as(oneTime.body()).isEqualTo(200);
    }

    // ------------------------------------------------------------------------------- internals

    private static long version(ApiClient client, String path) {
        return client.get(path + "?period=" + MONTH).numberField("version");
    }

    private static ApiResponse move(ApiClient client, String path, String schedule) {
        return client.patch(
                path,
                "{\"version\":%d,\"schedule\":%s}".formatted(version(client, path), schedule));
    }

    private static void pay(ApiClient client, UUID bill, String date, UUID account) {
        ApiResponse paid =
                client.put(
                        "/api/bills/" + bill + "/occurrences/" + date,
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(account));
        if (paid.status() != 200) {
            throw new AssertionError("could not pay: " + paid.body());
        }
    }

    private static String balanceOf(ApiClient client, UUID accountId) {
        return client.get("/api/accounts/" + accountId).stringField("balance");
    }
}
