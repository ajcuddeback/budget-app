package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.api.ApiClient;
import com.budgetowl.api.ApiResponse;
import com.budgetowl.api.NeedsYouCounts;
import com.budgetowl.billmatch.service.BillAutoMark;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A bank sync and a bill's statement names (#163, ADR-0083): a synced VOLTA row in range is linked
 * as the payment, never recorded twice; out of range it is asked about; and two syncs at once
 * decide it once.
 */
class BankBillMatchIT extends BankTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    private static int daysAgo() {
        return (int) ChronoUnit.DAYS.between(due(), today());
    }

    @Autowired private BillAutoMark autoMark;

    private UUID tecoBill(ApiClient owner, String amount, String extra) {
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"VOLTA","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}%s}
                        """
                                .formatted(amount, due().getDayOfMonth(), extra));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        UUID bill = UUID.fromString(made.stringField("id"));
        ApiResponse named =
                owner.put(
                        "/api/bills/" + bill + "/statement-names",
                        "{\"names\":[{\"matchText\":\"VOLTA\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);
        return bill;
    }

    private Map<String, Object> occurrence(UUID bill) {
        List<Map<String, Object>> found =
                jdbc.queryForList(
                        "SELECT status, transaction_id, status_source, recorded_transaction"
                                + " FROM bill_occurrences WHERE bill_id = ? AND due_date = ?",
                        bill,
                        due());
        return found.isEmpty() ? Map.of("status", "DUE") : found.getFirst();
    }

    @Test
    void a_synced_row_in_range_is_linked_as_the_payment_and_nothing_is_recorded_twice() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = tecoBill(home.owner(), "65.00", ",\"paidFromAccountId\":\"" + checking + "\"");
        bank("b1", "Everyday").row("t1", daysAgo(daysAgo()), "-65.00", "VOLTA PIONEER GAS");

        connectAndLink(home.owner(), "b1", checking);

        assertThat(rows(checking)).as("the bank's row only").isEqualTo(1);
        assertThat(accountBalance(home.owner(), checking))
                .as("moved by the bank's row alone")
                .isEqualByComparingTo("35.00");
        Map<String, Object> paid = occurrence(volta);
        assertThat(paid.get("status")).isEqualTo("PAID");
        assertThat(paid.get("status_source")).isEqualTo("AUTO_MATCHED");
        assertThat(paid.get("recorded_transaction")).as("linked, not recorded").isEqualTo(false);
        UUID row =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ?", UUID.class, checking);
        assertThat(paid.get("transaction_id")).isEqualTo(row);
        ApiResponse inbox = ok(home.viewer().get("/api/bill-matches"));
        assertThat(inbox.body())
                .contains("\"billName\":\"VOLTA\"")
                .contains("\"amount\":\"65.0000\"");
        assertThat(PUBLISHED).as("still no TransactionsCreated from a sync").isEmpty();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_match_outcomes WHERE decided_by IS NULL",
                                Long.class))
                .as("a sync's decision is Nightjar's own, not the owner's")
                .isEqualTo(1);
    }

    @Test
    void a_synced_row_out_of_range_is_asked_about_and_not_paid() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta =
                tecoBill(home.owner(), "70.00", ",\"amountVaries\":true,\"tolerance\":\"10.00\"");
        bank("b1", "Everyday").row("t1", daysAgo(daysAgo()), "-142.10", "VOLTA");

        connectAndLink(home.owner(), "b1", checking);

        assertThat(occurrence(volta).get("status")).isEqualTo("DUE");
        ApiResponse inbox = ok(home.owner().get("/api/bill-matches"));
        assertThat(inbox.body())
                .contains("\"reason\":\"OUT_OF_RANGE\"")
                .contains("\"asksTotal\":1");
        assertThat(NeedsYouCounts.assertSummaryMatchesReads(home.viewer()).get("billAsks").asLong())
                .isEqualTo(1);
        assertThat(accountBalance(home.owner(), checking)).isEqualByComparingTo("-42.10");
    }

    @Test
    void two_decisions_of_the_same_synced_rows_at_once_mark_them_once() throws Exception {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = tecoBill(home.owner(), "65.00", "");
        bank("b1", "Everyday").row("t1", daysAgo(daysAgo()), "-65.00", "VOLTA");
        connectAndLink(home.owner(), "b1", checking);
        UUID row =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ?", UUID.class, checking);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM transactions WHERE id = ?", UUID.class, row);
        // Back to undecided, as if the sync had just written it, then two at once.
        jdbc.update("DELETE FROM bill_match_outcomes");
        jdbc.update(
                "UPDATE bill_occurrences SET status = 'DUE', transaction_id = NULL,"
                        + " actual_amount = NULL, paid_date = NULL WHERE bill_id = ?",
                volta);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> runs =
                    List.of(
                            pool.submit(
                                    () -> {
                                        start.await();
                                        autoMark.onSynced(
                                                new BankRowsWritten(household, List.of(row)));
                                        return null;
                                    }),
                            pool.submit(
                                    () -> {
                                        start.await();
                                        autoMark.onSynced(
                                                new BankRowsWritten(household, List.of(row)));
                                        return null;
                                    }));
            start.countDown();
            for (Future<?> run : runs) {
                run.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM bill_match_outcomes", Long.class))
                .isEqualTo(1);
        assertThat(occurrence(volta).get("transaction_id")).isEqualTo(row);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE transaction_id = ?",
                                Long.class,
                                row))
                .isEqualTo(1);
        assertThat(rows(checking)).isEqualTo(1);
    }

    @Test
    void a_row_already_decided_is_never_decided_again_by_a_later_sync() {
        Household home = seedHousehold();
        UUID checking = createAccount(home.owner(), "Checking", null);
        UUID volta = tecoBill(home.owner(), "65.00", "");
        bank("b1", "Everyday").row("t1", daysAgo(daysAgo()), "-65.00", "VOLTA");
        UUID connection = connectAndLink(home.owner(), "b1", checking);
        String id =
                ok(home.owner().get("/api/bill-matches"))
                        .body()
                        .replaceAll("(?s).*\"marked\":\\[\\{\"id\":\"([^\"]+)\".*", "$1");
        ok(home.owner().post("/api/bill-matches/" + id + "/undo", null));
        UUID row =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE account_id = ?", UUID.class, checking);
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM transactions WHERE id = ?", UUID.class, row);

        autoMark.onSynced(new BankRowsWritten(household, List.of(row)));
        forgetQuota();
        ok(syncNow(home.owner(), connection));

        assertThat(occurrence(volta).get("status")).as("undone stays undone").isEqualTo("DUE");
        assertThat(rows(checking)).isEqualTo(1);
    }
}
