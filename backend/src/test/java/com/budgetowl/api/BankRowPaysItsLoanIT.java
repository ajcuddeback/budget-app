package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.BankRowsWritten;
import com.budgetowl.billmatch.service.BillAutoMark;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The owner's Tesla loan, 28 December 2026 (0.8.2): a bank row linked to its bill from Transactions
 * pays the nearest open date, at what was really paid, and the loan behind the bill follows exactly
 * once.
 *
 * <p>The bill: <i>Tesla Loan</i>, $441.90 every other Thursday counting from 24 December, set up in
 * November before a start date existed, so 12 and 26 November and 10 December were skipped by hand
 * and now read "before it starts". A <i>Tesla Loan</i> installment debt is linked to it. The row:
 * <i>Autopayplus</i>, -$886.79 in SoFi on Friday 25 December, synced on the 28th. The live instance
 * linked it to <b>7 January</b> from the phone's list (which offered 24 December, 7 and 21 January
 * as equals and chose none) and logged no payment on the loan, because the phone's debt box started
 * unticked and an absent {@code recordDebtPayment} meant "never".
 *
 * <p>The household's day is fixed at Monday 28 December 2026, 04:35 UTC, when the link was made.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
@CoversMoneyWrites(
        value = {
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean)",
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean, boolean)",
            "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID, boolean,"
                    + " boolean)"
        },
        writers = {com.budgetowl.planlink.service.PlanLinkService.class})
class BankRowPaysItsLoanIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate DEC_24 = LocalDate.parse("2026-12-24");
    private static final LocalDate JAN_7 = LocalDate.parse("2027-01-07");

    /** SoFi opens at $100.00 (the test accounts' opening balance); the row takes $886.79, once. */
    private static final String AFTER_THE_ROW = "-786.79";

    @Autowired private ReportTestBase.MovableClock clock;
    @Autowired private BillAutoMark autoMark;

    private int synced;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    private record Loan(ApiClient owner, UUID household, UUID sofi, UUID bill, UUID debt) {}

    /** The live instance's bill, debt and account, before the bank row arrives. */
    private Loan teslaLoan() {
        ApiClient owner = seedHousehold().owner();
        // Set up on 29 November, before a fortnightly bill's start date was its first payment.
        clock.moveTo(Instant.parse("2026-11-29T15:00:00Z"));
        UUID sofi = createAccount(owner, "SoFi Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Tesla Loan","expectedAmount":"441.90","schedule":
                         {"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY","anchorDate":"2026-11-12"},
                         "payUrl":"https://connect.secure.wellsfargo.com"}
                        """);
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        UUID bill = UUID.fromString(made.stringField("id"));
        for (String skipped : List.of("2026-11-12", "2026-11-26", "2026-12-10")) {
            ApiResponse skip =
                    owner.put(
                            "/api/bills/" + bill + "/occurrences/" + skipped,
                            "{\"status\":\"SKIPPED\"}");
            assertThat(skip.status()).as(skip.body()).isEqualTo(200);
        }
        // Counting from 24 December: the start date follows, and the skipped dates are kept.
        ApiResponse moved =
                owner.patch(
                        "/api/bills/" + bill,
                        """
                        {"version":%d,"schedule":{"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY",
                         "anchorDate":"2026-12-24"}}
                        """
                                .formatted(made.numberField("version")));
        assertThat(moved.stringField("startDate")).isEqualTo("2026-12-24");
        ApiResponse debt =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Tesla Loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                         "balance":"30000.00","balanceDate":"2026-11-29","apr":"6",
                         "minimumPayment":"957.45","billId":"%s"}
                        """
                                .formatted(bill));
        assertThat(debt.status()).as(debt.body()).isEqualTo(201);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, sofi);
        return new Loan(owner, household, sofi, bill, UUID.fromString(debt.stringField("id")));
    }

    /** The bank's row as a sync writes it, then the sync's own bill matcher, as BankSyncService. */
    private UUID syncedRow(Loan loan, UUID account, String date, String amount, String payee) {
        UUID payeeId =
                jdbc
                        .query(
                                "SELECT id FROM payees WHERE household_id = ? AND name = ?",
                                (row, index) -> row.getObject(1, UUID.class),
                                loan.household(),
                                payee)
                        .stream()
                        .findFirst()
                        .orElseGet(
                                () -> {
                                    UUID made = UUID.randomUUID();
                                    jdbc.update(
                                            "INSERT INTO payees (id, household_id, name)"
                                                    + " VALUES (?, ?, ?)",
                                            made,
                                            loan.household(),
                                            payee);
                                    return made;
                                });
        UUID row = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO transactions (id, household_id, account_id, date, amount, payee_id,
                                          status, external_id, note)
                VALUES (?, ?, ?, ?, CAST(? AS numeric), ?, 'CLEARED', ?, ?)
                """,
                row,
                loan.household(),
                account,
                LocalDate.parse(date),
                amount,
                payeeId,
                "sfin1:" + String.format("%064d", ++synced),
                "ACH: " + payee);
        autoMark.onSynced(new BankRowsWritten(loan.household(), List.of(row), false));
        autoMark.afterPairing(loan.household(), List.of(row));
        return row;
    }

    private UUID autopayplus(Loan loan) {
        return syncedRow(loan, loan.sofi(), "2026-12-25", "-886.79", "AutoPayPlus");
    }

    private static ApiResponse link(Loan loan, UUID row, LocalDate due, String debtBox) {
        return loan.owner()
                .post(
                        "/api/transactions/" + row + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"%s\"%s}"
                                .formatted(loan.bill(), due, debtBox));
    }

    private JsonNode occurrence(Loan loan, String period, LocalDate due) {
        ApiResponse listed = loan.owner().get("/api/bills?period=" + period);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        for (JsonNode bill : JSON.readTree(listed.body()).get("content")) {
            if (bill.get("id").asString().equals(loan.bill().toString())) {
                for (JsonNode each : bill.get("occurrences")) {
                    if (each.get("dueDate").asString().equals(due.toString())) {
                        return each;
                    }
                }
            }
        }
        throw new AssertionError("no " + due + " in " + period + ": " + listed.body());
    }

    private List<Map<String, Object>> payments(Loan loan) {
        return jdbc.queryForList(
                """
                SELECT p.amount, p.paid_date, o.due_date, p.plan_link_transaction_id
                  FROM debt_payments p LEFT JOIN bill_occurrences o ON o.id = p.bill_occurrence_id
                 WHERE p.debt_id = ?
                """,
                loan.debt());
    }

    private static BigDecimal debtBalance(Loan loan) {
        return new BigDecimal(loan.owner().get("/api/debts/" + loan.debt()).stringField("balance"));
    }

    private static void paidByTheRow(JsonNode date, UUID row) {
        assertThat(date.get("status").asString()).isEqualTo("PAID");
        assertThat(new BigDecimal(date.get("actualAmount").asString()))
                .as("what was really paid, not the $441.90 budgeted")
                .isEqualByComparingTo("886.79");
        assertThat(new BigDecimal(date.get("expectedAmount").asString()))
                .isEqualByComparingTo("441.90");
        assertThat(date.get("paidDate").asString()).isEqualTo("2026-12-25");
        assertThat(date.get("transactionId").asString()).isEqualTo(row.toString());
    }

    // ------------------------------------------------------------------------- A and B

    @Test
    void the_phones_link_pays_the_nearest_open_date_at_what_was_paid_and_the_loan_once() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autopayplus(loan);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("overdue").asBoolean()).isTrue();

        JsonNode offered =
                JSON.readTree(
                                loan.owner()
                                        .get("/api/transactions/" + row + "/plan-candidates")
                                        .body())
                        .get("bills");
        assertThat(offered.get(0).get("dueDate").asString())
                .as("the open date nearest the payment comes first")
                .isEqualTo("2026-12-24");
        for (JsonNode each : offered) {
            assertThat(LocalDate.parse(each.get("dueDate").asString()))
                    .as("never a date before the bill starts")
                    .isAfterOrEqualTo(DEC_24);
        }

        // Exactly what the phone sends with its debt box unticked: no recordDebtPayment at all.
        ApiResponse linked = link(loan, row, DEC_24, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        paidByTheRow(occurrence(loan, "2026-12", DEC_24), row);
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("DUE");
        assertThat(payments(loan)).hasSize(1);
        Map<String, Object> payment = payments(loan).getFirst();
        assertThat((BigDecimal) payment.get("amount")).isEqualByComparingTo("886.79");
        assertThat(payment.get("paid_date").toString()).isEqualTo("2026-12-25");
        assertThat(payment.get("due_date").toString()).isEqualTo("2026-12-24");
        assertThat(payment.get("plan_link_transaction_id").toString()).isEqualTo(row.toString());
        assertThat(debtBalance(loan)).as("the loan was paid down").isLessThan(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.sofi()))
                .as("the money left SoFi once, with the bank's row")
                .isEqualByComparingTo(AFTER_THE_ROW);

        // Undo removes only what the link recorded: the payment, and the date's paid state.
        assertThat(loan.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isEqualTo(204);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void a_date_before_the_bill_starts_is_never_offered_or_linkable() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);

        JsonNode december = occurrence(loan, "2026-12", LocalDate.parse("2026-12-10"));
        assertThat(december.get("status").asString()).isEqualTo("SKIPPED");
        assertThat(december.get("beforeStart").asBoolean()).isTrue();
        assertThat(link(loan, row, LocalDate.parse("2026-12-10"), "").status())
                .as("a settled date before the start")
                .isEqualTo(409);
        assertThat(link(loan, row, LocalDate.parse("2026-12-03"), "").status())
                .as("a date the bill never falls on")
                .isEqualTo(404);
        assertThat(payments(loan)).isEmpty();
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void saying_no_to_the_debt_box_stands() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autopayplus(loan);

        ApiResponse linked = link(loan, row, DEC_24, ",\"recordDebtPayment\":false");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("the person said no").isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    // ------------------------------------------------------------------------------- D

    /** The live instance as it was: 7 January paid by the row, 24 December open, no payments. */
    private UUID theOwnersState(Loan loan) {
        UUID row = autopayplus(loan);
        // Linked by hand to 7 January, with nothing on the loan: what 0.8.1 left.
        ApiResponse linked = link(loan, row, JAN_7, ",\"recordDebtPayment\":false");
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(payments(loan)).isEmpty();
        JsonNode dec24 = occurrence(loan, "2026-12", DEC_24);
        assertThat(dec24.get("status").asString()).isEqualTo("DUE");
        assertThat(dec24.get("overdue").asBoolean()).isTrue();
        assertThat(dec24.get("recorded").asBoolean()).as("no stored row").isFalse();
        return row;
    }

    // ----------------------------------------------- the security review of e4fd48dc (M1, M2, L)

    private ApiResponse typedOnTheLoan(Loan loan) {
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"2026-12-25\",\"amount\":\"886.79\"}");
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        return typed;
    }

    /** 24 December ticked paid from SoFi with the debt box on: a payment of its own, and a row. */
    private void tickedWithTheDebtBox(Loan loan) {
        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"requireTransaction\":true,"
                                                + "\"recordDebtPayment\":true}")
                                        .formatted(loan.sofi()));
        assertThat(ticked.status()).as(ticked.body()).isEqualTo(200);
    }

    @Test
    void m1a_an_older_phone_linking_far_ahead_after_the_payment_was_typed_pays_nothing_twice() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        // What an older phone sends with its box unticked: nothing.
        ApiResponse linked = link(loan, row, JAN_7, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("the typed one, and no other").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m1a_a_tick_that_recorded_its_own_row_is_another_real_payment_so_a_far_link_pays() {
        // Round 3 on 6645e877: 24 December holds the tick's own row, so it is never this row's
        // date. Two rows in the ledger are two real payments; if they are one, the ledger has a
        // duplicate, which pairing and delete take back with its payment (ADR-0086, decision 13).
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal sofi = accountBalance(loan.owner(), loan.sofi());

        ApiResponse linked = link(loan, row, JAN_7, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("one per row").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(sofi);
    }

    @Test
    void m2_an_older_phones_bills_sheet_that_unticked_the_box_pays_nothing() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        BigDecimal owed = debtBalance(loan);

        // "Use a transaction already recorded" from Bills, box unticked: no field at all.
        ApiResponse put =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                ("{\"status\":\"PAID\",\"transactionId\":\"%s\","
                                                + "\"requireTransaction\":true}")
                                        .formatted(row));

        assertThat(put.status()).as(put.body()).isEqualTo(200);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m2_filling_a_date_ticked_paid_with_no_transaction_pays_nothing_unless_asked() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        // Ticked with nothing behind it (an older client's bare tick).
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(200);
        BigDecimal owed = debtBalance(loan);

        ApiResponse filled = link(loan, row, DEC_24, "");

        assertThat(filled.status()).as(filled.body()).isEqualTo(200);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    // ------------------------------------- the re-review of 75c911d6: one rule (ADR-0086, 10)

    private ApiResponse linkFar(Loan loan, UUID row, String extra) {
        return link(loan, row, JAN_7, extra);
    }

    @Test
    void n1_needs_yous_mark_paid_on_a_row_a_week_early_pays_the_loan_once() {
        // Every other Thursday from 17 December: the 17th, then the 31st. The household's day is
        // the 28th, so the week-early payment for the 31st is on the 24th.
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID sofi = createAccount(owner, "SoFi Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car loan","expectedAmount":"441.90","schedule":
                         {"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY","anchorDate":"2026-12-17"}}
                        """);
        UUID bill = UUID.fromString(made.stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"30000.00","balanceDate":"2026-12-01","apr":"6",
                                         "minimumPayment":"957.45","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        assertThat(
                        owner.put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"AutoPayPlus\"}]}")
                                .status())
                .isEqualTo(200);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        Loan loan =
                new Loan(
                        owner,
                        jdbc.queryForObject(
                                "SELECT household_id FROM accounts WHERE id = ?", UUID.class, sofi),
                        sofi,
                        bill,
                        debt);
        // 17 December paid by its own bank row, and the loan with it (the matcher, in range).
        syncedRow(loan, sofi, "2026-12-17", "-441.90", "AutoPayPlus");
        assertThat(payments(loan)).hasSize(1);
        BigDecimal owed = debtBalance(loan);
        // 31 December paid on the 24th, a week early: nothing open near it, so Needs you asks.
        syncedRow(loan, sofi, "2026-12-24", "-441.90", "AutoPayPlus");
        ApiResponse inbox = owner.get("/api/bill-matches");
        assertThat(inbox.status()).as(inbox.body()).isEqualTo(200);
        JsonNode ask = JSON.readTree(inbox.body()).get("asks").get(0);
        assertThat(ask.toString()).contains("2026-12-31");

        ApiResponse paid =
                owner.post(
                        "/api/bill-matches/" + ask.get("id").asString() + "/mark-paid",
                        "{\"billId\":\"%s\",\"dueDate\":\"2026-12-31\"}".formatted(bill));

        assertThat(paid.status()).as(paid.body()).isIn(200, 204);
        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-31"))
                                .get("status")
                                .asString())
                .isEqualTo("PAID");
        assertThat(payments(loan)).as("each real payment once").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(owner, sofi))
                .isEqualByComparingTo("-783.80"); // 100 - 441.90 - 441.90
    }

    @Test
    void m1_true_to_a_far_date_after_a_typed_payment_links_and_says_already_logged() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        // What a 0.8.2 phone sends with its box left ticked.
        ApiResponse linked = linkFar(loan, row, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body())
                .contains("\"debtPaymentRecorded\":false")
                .contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("PAID");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m1_true_to_a_far_date_after_a_tick_that_recorded_its_own_row_pays_for_this_row() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal sofi = accountBalance(loan.owner(), loan.sofi());

        ApiResponse linked = linkFar(loan, row, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("one per row").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(sofi);
    }

    @Test
    void m1_true_with_second_debt_payment_records_a_second_on_purpose() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked =
                linkFar(loan, row, ",\"recordDebtPayment\":true,\"secondDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("the person said it is another payment").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_candidates_say_already_logged_for_a_far_date_so_the_box_starts_unticked() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);

        JsonNode bills =
                JSON.readTree(
                                loan.owner()
                                        .get("/api/transactions/" + row + "/plan-candidates")
                                        .body())
                        .get("bills");

        for (JsonNode each : bills) {
            assertThat(each.get("existingPayment").isNull())
                    .as("every date of the loan: %s", each.get("dueDate"))
                    .isFalse();
            assertThat(new BigDecimal(each.get("existingPayment").get("amount").asString()))
                    .isEqualByComparingTo("886.79");
        }
    }

    @Test
    void already_paid_near_a_typed_payment_claiming_the_chosen_date_absent_links_and_skips() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = link(loan, row, DEC_24, "");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void already_paid_near_a_far_link_with_nothing_on_the_loan_pays_it_whatever_the_distance() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = linkFar(loan, row, "");

        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
        assertThat(payments(loan).getFirst().get("due_date").toString()).isEqualTo("2027-01-07");
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void already_paid_near_two_rows_of_a_weekly_bill_each_pay_the_loan() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID checking = createAccount(owner, "Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Truck loan","expectedAmount":"50.00","schedule":
                         {"kind":"WEEKLY","dayOfWeek":"THURSDAY"}}
                        """);
        UUID bill = UUID.fromString(made.stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Truck loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"5000.00","balanceDate":"2026-12-01","apr":"6",
                                         "minimumPayment":"216.67","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        clock.moveTo(Instant.parse("2026-12-28T12:00:00Z"));
        Loan loan =
                new Loan(
                        owner,
                        jdbc.queryForObject(
                                "SELECT household_id FROM accounts WHERE id = ?",
                                UUID.class,
                                checking),
                        checking,
                        bill,
                        debt);
        UUID first = syncedRow(loan, checking, "2026-12-18", "-50.00", "Truck Co");
        UUID second = syncedRow(loan, checking, "2026-12-25", "-50.00", "Truck Co");

        assertThat(link(loan, first, LocalDate.parse("2026-12-17"), "").body())
                .contains("\"debtPaymentRecorded\":true");
        // 17 December's payment names the other row: another real payment, so this one pays too.
        assertThat(link(loan, second, LocalDate.parse("2026-12-24"), "").body())
                .contains("\"debtPaymentRecorded\":true");

        assertThat(payments(loan)).hasSize(2);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo("0.00");
    }

    // --------------------- the review of 6645e877 (limit 2): the Bills sheet says what was done

    private ApiResponse sheetLink(Loan loan, UUID row, LocalDate due, String extra) {
        return loan.owner()
                .put(
                        "/api/bills/" + loan.bill() + "/occurrences/" + due,
                        "{\"status\":\"PAID\",\"transactionId\":\"%s\"%s}".formatted(row, extra));
    }

    @Test
    void the_sheets_link_past_a_typed_payment_says_already_logged_and_records_nothing() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = sheetLink(loan, row, JAN_7, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body())
                .as("never the box as it was sent")
                .contains("\"debtPaymentRecorded\":false")
                .contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("PAID");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_sheets_link_with_second_debt_payment_records_a_second_and_says_so() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked =
                sheetLink(
                        loan, row, JAN_7, ",\"recordDebtPayment\":true,\"secondDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body())
                .contains("\"debtPaymentRecorded\":true")
                .doesNotContain("debtPaymentSkipped");
        assertThat(payments(loan)).as("the person said it is another payment").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_sheets_link_with_nothing_on_the_loan_records_it_and_says_so() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = sheetLink(loan, row, DEC_24, ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
        assertThat(sheetLink(loan, row, DEC_24, ",\"recordDebtPayment\":true").body())
                .as("a repeat answers what stands")
                .contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
    }

    @Test
    void a_tick_says_whether_the_loan_was_paid_down() {
        Loan loan = teslaLoan();
        BigDecimal owed = debtBalance(loan);

        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"recordDebtPayment\":true}")
                                        .formatted(loan.sofi()));

        assertThat(ticked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                        "{\"status\":\"DUE\"}")
                                .body())
                .contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
    }

    @Test
    void the_sheets_rows_each_say_whether_the_loan_already_has_them() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        typedOnTheLoan(loan);

        JsonNode picked =
                JSON.readTree(
                        loan.owner()
                                .get(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + JAN_7
                                                + "/transaction-candidates")
                                .body());

        JsonNode theRow = null;
        for (JsonNode each : picked.get("transactions")) {
            if (each.get("id").asString().equals(row.toString())) {
                theRow = each;
            }
        }
        assertThat(theRow).as(picked.toString()).isNotNull();
        assertThat(new BigDecimal(theRow.get("existingPayment").get("amount").asString()))
                .as("Jan 7's own claim is empty; this row's real payment is already on the loan")
                .isEqualByComparingTo("886.79");
    }

    // ------------------------- round 3 on 6645e877: claims, not "near" (ADR-0086, decision 10)

    private static final String INSTALLMENT = "441.90";

    /** Every other Thursday from 17 December, a loan behind it, and the bank's name for it. */
    private Loan fortnightly() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID sofi = createAccount(owner, "SoFi Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Car loan","expectedAmount":"441.90","schedule":
                                         {"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY",
                                          "anchorDate":"2026-12-17"}}
                                        """)
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"30000.00","balanceDate":"2026-12-01","apr":"6",
                                         "minimumPayment":"957.45","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        assertThat(
                        owner.put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"AutoPayPlus\"}]}")
                                .status())
                .isEqualTo(200);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        return new Loan(
                owner,
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, sofi),
                sofi,
                bill,
                debt);
    }

    private UUID occurrenceId(Loan loan, String due) {
        return jdbc.queryForObject(
                "SELECT id FROM bill_occurrences WHERE bill_id = ? AND due_date = ?",
                UUID.class,
                loan.bill(),
                LocalDate.parse(due));
    }

    /** The early row for 31 December, on the 24th, marked to the 31st from Needs you. */
    private void theNextInstallmentPaidEarly(Loan loan) {
        syncedRow(loan, loan.sofi(), "2026-12-24", "-" + INSTALLMENT, "AutoPayPlus");
        JsonNode asks = JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("asks");
        JsonNode ask = null;
        for (JsonNode each : asks) {
            if (each.toString().contains("2026-12-31")) {
                ask = each;
            }
        }
        assertThat(ask).as(asks.toString()).isNotNull();
        ApiResponse paid =
                loan.owner()
                        .post(
                                "/api/bill-matches/" + ask.get("id").asString() + "/mark-paid",
                                "{\"billId\":\"%s\",\"dueDate\":\"2026-12-31\"}"
                                        .formatted(loan.bill()));
        assertThat(paid.status()).as(paid.body()).isIn(200, 204);
    }

    /** The oracle: two installments of $441.90 on the loan, and the balance down for both. */
    private void bothInstallmentsPaidTheLoan(Loan loan, BigDecimal afterTheFirst) {
        List<Map<String, Object>> made = payments(loan);
        assertThat(made).as("one payment per real payment").hasSize(2);
        assertThat(
                        made.stream()
                                .map(row -> (BigDecimal) row.get("amount"))
                                .reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("883.80");
        assertThat(debtBalance(loan))
                .as("the second installment paid it down")
                .isLessThan(afterTheFirst);
    }

    @Test
    void h1_a_ticked_date_its_row_filled_then_the_next_paid_early_pays_the_loan_twice() {
        Loan loan = fortnightly();
        // 17 December ticked with nothing recorded, and its loan payment logged naming no row.
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"441.90\"}")
                                .status())
                .isEqualTo(200);
        ApiResponse logged =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"2026-12-17\",\"amount\":\"441.90\","
                                        + "\"billOccurrenceId\":\"%s\"}"
                                                .formatted(occurrenceId(loan, "2026-12-17")));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        // Its bank row fills it.
        UUID r0 = syncedRow(loan, loan.sofi(), "2026-12-17", "-" + INSTALLMENT, "AutoPayPlus");
        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-17"))
                                .get("transactionId")
                                .asString())
                .isEqualTo(r0.toString());
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.sofi()))
                .as("each row once")
                .isEqualByComparingTo("-783.80");
    }

    @Test
    void h1_a_date_paid_from_the_account_then_the_next_paid_early_pays_the_loan_twice() {
        Loan loan = fortnightly();
        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"requireTransaction\":true,\"recordDebtPayment\":true}")
                                        .formatted(loan.sofi()));
        assertThat(ticked.status()).as(ticked.body()).isEqualTo(200);
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.sofi()))
                .as("the tick's own row, and the bank's")
                .isEqualByComparingTo("-783.80");
    }

    @Test
    void h1_a_payment_typed_on_the_loan_then_the_next_paid_early_pays_the_loan_twice() {
        Loan loan = fortnightly();
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                ("{\"paidDate\":\"2026-12-17\",\"amount\":\"441.90\","
                                                + "\"paidFromAccountId\":\"%s\",\"recordTransaction\":true,"
                                                + "\"billDueDate\":\"2026-12-17\"}")
                                        .formatted(loan.sofi()));
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.sofi()))
                .as("the typed payment's row, and the bank's")
                .isEqualByComparingTo("-783.80");
    }

    @Test
    void rule_2_a_tick_naming_no_row_answers_the_row_its_date_claims() {
        Loan loan = fortnightly();
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"441.90\"}")
                                .status())
                .isEqualTo(200);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-17\",\"amount\":\"441.90\","
                                                + "\"billOccurrenceId\":\"%s\"}"
                                                        .formatted(
                                                                occurrenceId(loan, "2026-12-17")))
                                .status())
                .isEqualTo(201);
        BigDecimal owed = debtBalance(loan);
        // The bank's row for the 17th, a day late, linked by hand to the 31st: the tick was it.
        UUID row = jdbcRow(loan, "2026-12-18");

        ApiResponse linked =
                loan.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"2026-12-31\"}"
                                        .formatted(loan.bill()));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
    }

    @Test
    void rule_1_a_payment_naming_the_chosen_date_answers_a_fill() {
        Loan loan = teslaLoan();
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                        "{\"status\":\"PAID\",\"actualAmount\":\"441.90\"}")
                                .status())
                .isEqualTo(200);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-24\",\"amount\":\"441.90\","
                                                + "\"billOccurrenceId\":\"%s\"}"
                                                        .formatted(occurrenceIdOf(loan, DEC_24)))
                                .status())
                .isEqualTo(201);
        UUID row = autopayplus(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = link(loan, row, DEC_24, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
    }

    @Test
    void weak_evidence_a_typed_payment_with_no_claim_beside_the_row_holds_and_asks() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID sofi = createAccount(owner, "SoFi Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Truck loan","expectedAmount":"500.00","schedule":
                                         {"kind":"MONTHLY","dayOfMonth":1}}
                                        """)
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Truck loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"20000.00","balanceDate":"2026-12-01","apr":"5",
                                         "minimumPayment":"500.00","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        Loan loan =
                new Loan(
                        owner,
                        jdbc.queryForObject(
                                "SELECT household_id FROM accounts WHERE id = ?", UUID.class, sofi),
                        sofi,
                        bill,
                        debt);
        // Typed on the 18th, ten days or more from every 1st: it claims no date.
        assertThat(
                        owner.post(
                                        "/api/debts/" + debt + "/payments",
                                        "{\"paidDate\":\"2026-12-18\",\"amount\":\"500.00\"}")
                                .status())
                .isEqualTo(201);
        BigDecimal owed = debtBalance(loan);
        UUID row = syncedRow(loan, sofi, "2026-12-19", "-500.00", "TRUCK FINANCE");

        // Linked to 1 February, which the typed payment may not claim: only the amount and the day
        // say it may be the same payment. The box left out: the link holds the pay-down and asks.
        ApiResponse linked =
                owner.post(
                        "/api/transactions/" + row + "/plan-link",
                        "{\"billId\":\"%s\",\"dueDate\":\"2027-02-01\"}".formatted(bill));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("never decided silently: asked").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT debt_payment_held FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND due_date = DATE '2027-02-01'",
                                Boolean.class,
                                bill))
                .isTrue();
        JsonNode inbox = JSON.readTree(owner.get("/api/bill-matches").body());
        assertThat(inbox.get("claimAsks").toString() + inbox.get("heldAsks").toString())
                .as("Needs you asks about the date")
                .contains("2027-02-01");
        assertThat(accountBalance(owner, sofi)).isEqualByComparingTo("-400.00");
    }

    private UUID occurrenceIdOf(Loan loan, LocalDate due) {
        return occurrenceId(loan, due.toString());
    }

    /** A bank row for the installment that no matcher has seen: linked by hand only. */
    private UUID jdbcRow(Loan loan, String date) {
        UUID row = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO transactions (id, household_id, account_id, date, amount, status,
                                          external_id)
                VALUES (?, ?, ?, ?, CAST(? AS numeric), 'CLEARED', ?)
                """,
                row,
                loan.household(),
                loan.sofi(),
                LocalDate.parse(date),
                "-" + INSTALLMENT,
                "sfin1:" + String.format("%064d", ++synced));
        return row;
    }

    // ----------------------------------------- upgrading: what 0.8.2 left is left alone

    private Map<String, Object> household(Loan loan) {
        Map<String, Object> state = new TreeMap<>();
        state.put(
                "dates",
                jdbc.queryForList(
                        """
                        SELECT due_date, status, actual_amount, paid_date, transaction_id,
                               recorded_transaction, debt_payment_held, version
                          FROM bill_occurrences WHERE bill_id = ? ORDER BY due_date
                        """,
                        loan.bill()));
        state.put(
                "payments",
                jdbc.queryForList(
                        "SELECT id, amount FROM debt_payments WHERE household_id = ? ORDER BY id",
                        loan.household()));
        state.put(
                "rows",
                jdbc.queryForList(
                        "SELECT id, date, amount, version FROM transactions WHERE household_id = ?"
                                + " ORDER BY id",
                        loan.household()));
        return state;
    }

    @Test
    void a_bank_row_0_8_2_linked_to_a_far_date_is_left_as_it_is_after_the_upgrade() {
        // What 0.8.2 left: the bank's $886.79 of 25 December on 7 January, 24 December open, and
        // the loan never paid. There is no migration and no rewrite: nothing changes by itself.
        Loan loan = teslaLoan();
        UUID row = theOwnersState(loan);
        Map<String, Object> before = household(loan);

        // What the new code does on its own: the lists are read, and the nightly sync's matcher
        // passes over the row again.
        for (String period : List.of("2026-11", "2026-12", "2027-01")) {
            ApiResponse listed = loan.owner().get("/api/bills?period=" + period);
            assertThat(listed.status()).as(listed.body()).isEqualTo(200);
            assertThat(listed.body()).doesNotContain("belongsOn").doesNotContain("debtNotPaidDown");
        }
        assertThat(loan.owner().get("/api/bill-matches").status()).isEqualTo(200);
        assertThat(loan.owner().get("/api/transactions/" + row + "/plan-candidates").status())
                .isEqualTo(200);
        autoMark.onSynced(new BankRowsWritten(loan.household(), List.of(row), false));
        autoMark.afterPairing(loan.household(), List.of(row));

        assertThat(household(loan)).as("nothing rewritten").isEqualTo(before);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo("30000.00");
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
        JsonNode jan7 = occurrence(loan, "2027-01", JAN_7);
        assertThat(jan7.get("status").asString()).isEqualTo("PAID");
        assertThat(jan7.get("transactionId").asString()).isEqualTo(row.toString());
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
    }
}
