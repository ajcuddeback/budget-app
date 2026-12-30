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
 * The AutoFin loan, 28 December 2026 (0.8.2): a bank row linked to its bill from Transactions pays
 * the nearest open date, at what was really paid, and the loan behind the bill follows exactly
 * once.
 *
 * <p>The bill: <i>AutoFin Loan</i>, $418.20 every other Thursday counting from 24 December, set up
 * in November before a start date existed, so 12 and 26 November and 10 December were skipped by
 * hand and now read "before it starts". A <i>AutoFin Loan</i> installment debt is linked to it. The
 * row: <i>AutoFinPay</i>, -$852.40 in Riverbank on Friday 25 December, synced on the 28th. The live
 * instance linked it to <b>7 January</b> from the phone's list (which offered 24 December, 7 and 21
 * January as equals and chose none) and logged no payment on the loan, because the phone's debt box
 * started unticked and an absent {@code recordDebtPayment} meant "never".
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

    /**
     * Riverbank opens at $100.00 (the test accounts' opening balance); the row takes $852.40, once.
     */
    private static final String AFTER_THE_ROW = "-752.40";

    @Autowired private ReportTestBase.MovableClock clock;
    @Autowired private BillAutoMark autoMark;

    private int synced;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    private record Loan(ApiClient owner, UUID household, UUID riverbank, UUID bill, UUID debt) {}

    /** The live instance's bill, debt and account, before the bank row arrives. */
    private Loan autoFinLoan() {
        ApiClient owner = seedHousehold().owner();
        // Set up on 29 November, before a fortnightly bill's start date was its first payment.
        clock.moveTo(Instant.parse("2026-11-29T15:00:00Z"));
        UUID riverbank = createAccount(owner, "Riverbank Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"AutoFin Loan","expectedAmount":"418.20","schedule":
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
                        {"name":"AutoFin Loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                         "balance":"30000.00","balanceDate":"2026-11-29","apr":"6",
                         "minimumPayment":"906.10","billId":"%s"}
                        """
                                .formatted(bill));
        assertThat(debt.status()).as(debt.body()).isEqualTo(201);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        UUID household =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, riverbank);
        return new Loan(owner, household, riverbank, bill, UUID.fromString(debt.stringField("id")));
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

    private UUID autoFinPay(Loan loan) {
        return syncedRow(loan, loan.riverbank(), "2026-12-25", "-852.40", "AutoFinPay");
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
                .as("what was really paid, not the $418.20 budgeted")
                .isEqualByComparingTo("852.40");
        assertThat(new BigDecimal(date.get("expectedAmount").asString()))
                .isEqualByComparingTo("418.20");
        assertThat(date.get("paidDate").asString()).isEqualTo("2026-12-25");
        assertThat(date.get("transactionId").asString()).isEqualTo(row.toString());
    }

    // ------------------------------------------------------------------------- A and B

    @Test
    void the_phones_link_pays_the_nearest_open_date_at_what_was_paid_and_the_loan_once() {
        Loan loan = autoFinLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autoFinPay(loan);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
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
        assertThat((BigDecimal) payment.get("amount")).isEqualByComparingTo("852.40");
        assertThat(payment.get("paid_date").toString()).isEqualTo("2026-12-25");
        assertThat(payment.get("due_date").toString()).isEqualTo("2026-12-24");
        assertThat(payment.get("plan_link_transaction_id").toString()).isEqualTo(row.toString());
        assertThat(debtBalance(loan)).as("the loan was paid down").isLessThan(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("the money left Riverbank once, with the bank's row")
                .isEqualByComparingTo(AFTER_THE_ROW);

        // Undo removes only what the link recorded: the payment, and the date's paid state.
        assertThat(loan.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isEqualTo(204);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void a_date_before_the_bill_starts_is_never_offered_or_linkable() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);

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
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void saying_no_to_the_debt_box_stands() {
        Loan loan = autoFinLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autoFinPay(loan);

        ApiResponse linked = link(loan, row, DEC_24, ",\"recordDebtPayment\":false");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("the person said no").isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    // ------------------------------------------------------------------------------- D

    /** The live instance as it was: 7 January paid by the row, 24 December open, no payments. */
    private UUID theOwnersState(Loan loan) {
        UUID row = autoFinPay(loan);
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
                                "{\"paidDate\":\"2026-12-25\",\"amount\":\"852.40\"}");
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        return typed;
    }

    /**
     * 24 December ticked paid from Riverbank with the debt box on: a payment of its own, and a row.
     */
    private void tickedWithTheDebtBox(Loan loan) {
        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"requireTransaction\":true,"
                                                + "\"recordDebtPayment\":true}")
                                        .formatted(loan.riverbank()));
        assertThat(ticked.status()).as(ticked.body()).isEqualTo(200);
    }

    @Test
    void m1a_an_older_phone_linking_far_ahead_after_the_payment_was_typed_asks_and_pays_nothing() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        // What an older phone sends with its box unticked: nothing.
        ApiResponse linked = link(loan, row, JAN_7, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("the typed one, and no other").hasSize(1);
        askedAbout(loan, JAN_7, "852.40", "2026-12-25");
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m1a_a_tick_that_recorded_its_own_row_is_another_real_payment_so_a_far_link_pays() {
        // Round 3 on 6645e877: 24 December holds the tick's own row, so it is never this row's
        // date. Two rows in the ledger are two real payments; if they are one, the ledger has a
        // duplicate, which pairing and delete take back with its payment (ADR-0086, decision 13).
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal riverbank = accountBalance(loan.owner(), loan.riverbank());

        ApiResponse linked = link(loan, row, JAN_7, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("one per row").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo(riverbank);
    }

    @Test
    void m2_an_older_phones_bills_sheet_that_unticked_the_box_pays_nothing() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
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
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m2_filling_a_date_ticked_paid_with_no_transaction_pays_nothing_unless_asked() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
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
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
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
        UUID riverbank = createAccount(owner, "Riverbank Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car loan","expectedAmount":"418.20","schedule":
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
                                         "minimumPayment":"906.10","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        assertThat(
                        owner.put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"AutoFinPay\"}]}")
                                .status())
                .isEqualTo(200);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        Loan loan =
                new Loan(
                        owner,
                        jdbc.queryForObject(
                                "SELECT household_id FROM accounts WHERE id = ?",
                                UUID.class,
                                riverbank),
                        riverbank,
                        bill,
                        debt);
        // 17 December paid by its own bank row, and the loan with it (the matcher, in range).
        syncedRow(loan, riverbank, "2026-12-17", "-418.20", "AutoFinPay");
        assertThat(payments(loan)).hasSize(1);
        BigDecimal owed = debtBalance(loan);
        // 31 December paid on the 24th, a week early: nothing open near it, so Needs you asks.
        syncedRow(loan, riverbank, "2026-12-24", "-418.20", "AutoFinPay");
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
        assertThat(accountBalance(owner, riverbank))
                .isEqualByComparingTo("-736.40"); // 100 - 418.20 - 418.20
    }

    @Test
    void item3_an_older_phones_explicit_yes_to_a_far_date_after_a_typed_payment_is_asked() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        // What a 0.8.2 phone sends with its box left ticked: never a silent skip (round 4, item 3).
        ApiResponse linked = linkFar(loan, row, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body())
                .contains("\"debtPaymentRecorded\":false")
                .doesNotContain("ALREADY_LOGGED");
        askedAbout(loan, JAN_7, "852.40", "2026-12-25");
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("PAID");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m1_true_to_a_far_date_after_a_tick_that_recorded_its_own_row_pays_for_this_row() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal riverbank = accountBalance(loan.owner(), loan.riverbank());

        ApiResponse linked = linkFar(loan, row, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("one per row").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo(riverbank);
    }

    @Test
    void m1_true_with_second_debt_payment_records_a_second_on_purpose() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked =
                linkFar(loan, row, ",\"recordDebtPayment\":true,\"secondDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("the person said it is another payment").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_candidates_say_already_logged_for_a_far_date_so_the_box_starts_unticked() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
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
                    .isEqualByComparingTo("852.40");
        }
    }

    @Test
    void already_paid_near_a_typed_payment_claiming_the_chosen_date_absent_links_and_skips() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = link(loan, row, DEC_24, "");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void already_paid_near_a_far_link_with_nothing_on_the_loan_pays_it_whatever_the_distance() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = linkFar(loan, row, "");

        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
        assertThat(payments(loan).getFirst().get("due_date").toString()).isEqualTo("2027-01-07");
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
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
    void the_sheets_link_past_a_typed_payment_records_nothing_and_asks() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = sheetLink(loan, row, JAN_7, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body())
                .as("never the box as it was sent")
                .contains("\"debtPaymentRecorded\":false");
        askedAbout(loan, JAN_7, "852.40", "2026-12-25");
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("PAID");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_sheets_link_with_second_debt_payment_records_a_second_and_says_so() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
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
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_sheets_link_with_nothing_on_the_loan_records_it_and_says_so() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        BigDecimal owed = debtBalance(loan);

        ApiResponse linked = sheetLink(loan, row, DEC_24, ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
        assertThat(sheetLink(loan, row, DEC_24, ",\"recordDebtPayment\":true").body())
                .as("a repeat answers what stands")
                .contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).hasSize(1);
    }

    @Test
    void a_tick_says_whether_the_loan_was_paid_down() {
        Loan loan = autoFinLoan();
        BigDecimal owed = debtBalance(loan);

        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"recordDebtPayment\":true}")
                                        .formatted(loan.riverbank()));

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
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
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
                .isEqualByComparingTo("852.40");
    }

    // ------------------------- round 3 on 6645e877: claims, not "near" (ADR-0086, decision 10)

    private static final String INSTALLMENT = "418.20";

    /** Every other Thursday from 17 December, a loan behind it, and the bank's name for it. */
    private Loan fortnightly() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID riverbank = createAccount(owner, "Riverbank Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Car loan","expectedAmount":"418.20","schedule":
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
                                         "minimumPayment":"906.10","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        assertThat(
                        owner.put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"AutoFinPay\"}]}")
                                .status())
                .isEqualTo(200);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        return new Loan(
                owner,
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, riverbank),
                riverbank,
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
        syncedRow(loan, loan.riverbank(), "2026-12-24", "-" + INSTALLMENT, "AutoFinPay");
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

    /** The oracle: two installments of $418.20 on the loan, and the balance down for both. */
    private void bothInstallmentsPaidTheLoan(Loan loan, BigDecimal afterTheFirst) {
        List<Map<String, Object>> made = payments(loan);
        assertThat(made).as("one payment per real payment").hasSize(2);
        assertThat(
                        made.stream()
                                .map(row -> (BigDecimal) row.get("amount"))
                                .reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("836.40");
        assertThat(debtBalance(loan))
                .as("the second installment paid it down")
                .isLessThan(afterTheFirst);
        // Exactly what the same two payments typed on a twin loan with no bill leave: the debt's
        // own arithmetic, never the rule under test.
        assertThat(debtBalance(loan))
                .isEqualByComparingTo(twinBalance(loan, "30000.00", "906.10", "CAR_LOAN"));
    }

    /**
     * The balance a loan with no bill (so no link, no rule) reaches from the same opening balance,
     * rate and date, with exactly the payments this loan has, typed by hand.
     */
    private BigDecimal twinBalance(Loan loan, String balance, String minimum, String type) {
        UUID twin =
                UUID.fromString(
                        loan.owner()
                                .post(
                                        "/api/debts",
                                        ("{\"name\":\"Twin\",\"kind\":\"INSTALLMENT\",\"type\":\"%s\","
                                                        + "\"balance\":\"%s\",\"balanceDate\":\"2026-12-01\","
                                                        + "\"apr\":\"6\",\"minimumPayment\":\"%s\"}")
                                                .formatted(type, balance, minimum))
                                .stringField("id"));
        for (Map<String, Object> paid :
                jdbc.queryForList(
                        "SELECT paid_date, amount FROM debt_payments WHERE debt_id = ?"
                                + " ORDER BY paid_date, created_at",
                        loan.debt())) {
            ApiResponse typed =
                    loan.owner()
                            .post(
                                    "/api/debts/" + twin + "/payments",
                                    ("{\"paidDate\":\"%s\",\"amount\":\"%s\","
                                                    + "\"confirmSecondPayment\":true}")
                                            .formatted(
                                                    paid.get("paid_date"),
                                                    ((BigDecimal) paid.get("amount"))
                                                            .toPlainString()));
            assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        }
        return new BigDecimal(loan.owner().get("/api/debts/" + twin).stringField("balance"));
    }

    @Test
    void h1_a_ticked_date_its_row_filled_then_the_next_paid_early_pays_the_loan_twice() {
        Loan loan = fortnightly();
        // 17 December ticked with nothing recorded, and its loan payment logged naming no row.
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"418.20\"}")
                                .status())
                .isEqualTo(200);
        ApiResponse logged =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"2026-12-17\",\"amount\":\"418.20\","
                                        + "\"billOccurrenceId\":\"%s\"}"
                                                .formatted(occurrenceId(loan, "2026-12-17")));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        // Its bank row fills it.
        UUID r0 = syncedRow(loan, loan.riverbank(), "2026-12-17", "-" + INSTALLMENT, "AutoFinPay");
        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-17"))
                                .get("transactionId")
                                .asString())
                .isEqualTo(r0.toString());
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("each row once")
                .isEqualByComparingTo("-736.40");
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
                                        .formatted(loan.riverbank()));
        assertThat(ticked.status()).as(ticked.body()).isEqualTo(200);
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("the tick's own row, and the bank's")
                .isEqualByComparingTo("-736.40");
    }

    @Test
    void h1_a_payment_typed_on_the_loan_then_the_next_paid_early_pays_the_loan_twice() {
        Loan loan = fortnightly();
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                ("{\"paidDate\":\"2026-12-17\",\"amount\":\"418.20\","
                                                + "\"paidFromAccountId\":\"%s\",\"recordTransaction\":true,"
                                                + "\"billDueDate\":\"2026-12-17\"}")
                                        .formatted(loan.riverbank()));
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        assertThat(payments(loan)).hasSize(1);
        BigDecimal afterTheFirst = debtBalance(loan);

        theNextInstallmentPaidEarly(loan);

        bothInstallmentsPaidTheLoan(loan, afterTheFirst);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("the typed payment's row, and the bank's")
                .isEqualByComparingTo("-736.40");
    }

    @Test
    void rule_2_a_tick_naming_no_row_on_the_rows_own_date_is_asked_about() {
        Loan loan = fortnightly();
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"418.20\"}")
                                .status())
                .isEqualTo(200);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-17\",\"amount\":\"418.20\","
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
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        askedAbout(loan, LocalDate.parse("2026-12-31"), "418.20", "2026-12-17");
    }

    @Test
    void rule_1_a_payment_naming_the_chosen_date_answers_a_fill() {
        Loan loan = autoFinLoan();
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                        "{\"status\":\"PAID\",\"actualAmount\":\"418.20\"}")
                                .status())
                .isEqualTo(200);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-24\",\"amount\":\"418.20\","
                                                + "\"billOccurrenceId\":\"%s\"}"
                                                        .formatted(occurrenceIdOf(loan, DEC_24)))
                                .status())
                .isEqualTo(201);
        UUID row = autoFinPay(loan);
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
        UUID riverbank = createAccount(owner, "Riverbank Checking", null);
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
                                "SELECT household_id FROM accounts WHERE id = ?",
                                UUID.class,
                                riverbank),
                        riverbank,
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
        UUID row = syncedRow(loan, riverbank, "2026-12-19", "-500.00", "TRUCK FINANCE");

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
        assertThat(accountBalance(owner, riverbank)).isEqualByComparingTo("-400.00");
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
                loan.riverbank(),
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
        // What 0.8.2 left: the bank's $852.40 of 25 December on 7 January, 24 December open, and
        // the loan never paid. There is no migration and no rewrite: nothing changes by itself.
        Loan loan = autoFinLoan();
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
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
        JsonNode jan7 = occurrence(loan, "2027-01", JAN_7);
        assertThat(jan7.get("status").asString()).isEqualTo("PAID");
        assertThat(jan7.get("transactionId").asString()).isEqualTo(row.toString());
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
    }

    // ---------------------------------------------------------------- round 4 on ba28a2a2

    /** Needs you asks about this date, naming the payment that may be this one; nothing logged. */
    private void askedAbout(Loan loan, LocalDate due, String amount, String paidOn) {
        assertThat(
                        jdbc.queryForObject(
                                "SELECT debt_payment_held FROM bill_occurrences WHERE bill_id = ?"
                                        + " AND due_date = ?",
                                Boolean.class,
                                loan.bill(),
                                due))
                .as("the pay-down is held back")
                .isTrue();
        JsonNode asks =
                JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("claimAsks");
        JsonNode ask = null;
        for (JsonNode each : asks) {
            if (each.get("dueDate").asString().equals(due.toString())) {
                ask = each;
            }
        }
        assertThat(ask).as("Needs you names the payment: %s", asks).isNotNull();
        assertThat(new BigDecimal(ask.get("paymentAmount").asString()))
                .isEqualByComparingTo(amount);
        assertThat(ask.get("paymentDate").asString()).isEqualTo(paidOn);
    }

    private JsonNode claimAsk(Loan loan, LocalDate due) {
        for (JsonNode each :
                JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("claimAsks")) {
            if (each.get("dueDate").asString().equals(due.toString())) {
                return each;
            }
        }
        throw new AssertionError("no question about " + due);
    }

    private static final String WEEKLY = "300.00";

    /** Every Thursday from 17 December, a $10,000 loan at 6% behind it. */
    private Loan weekly() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Boat loan","expectedAmount":"300.00","schedule":
                                         {"kind":"WEEKLY","dayOfWeek":"THURSDAY"}}
                                        """)
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Boat loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"10000.00","balanceDate":"2026-12-01","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(bill))
                                .stringField("id"));
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        return new Loan(
                owner,
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, checking),
                checking,
                bill,
                debt);
    }

    @Test
    void item1b_a_typed_payments_claim_does_not_move_when_the_other_date_is_paid() {
        // The typed $300 of 20 December claims the 17th, for good.
        // Before round 4 its claim moved to "a date nothing has paid yet" once the 17th was paid,
        // so the 24th's own bank row found it, logged nothing, and the 24th never reached the loan.
        Loan loan = weekly();
        // Three dates open near the 20th, so the form asks which (round 5); the person says the
        // 17th, and the claim is stored as it is written.
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-20\",\"amount\":\"300.00\","
                                                + "\"billDueDate\":\"2026-12-17\"}")
                                .status())
                .isEqualTo(201);
        // The 17th then gets a payment of its own: ticked, and logged on the loan for that date.
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"300.00\"}")
                                .status())
                .isEqualTo(200);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/debts/" + loan.debt() + "/payments",
                                        "{\"paidDate\":\"2026-12-17\",\"amount\":\"300.00\","
                                                + "\"billOccurrenceId\":\"%s\"}"
                                                        .formatted(
                                                                occurrenceId(loan, "2026-12-17")))
                                .status())
                .isEqualTo(201);
        assertThat(payments(loan)).hasSize(2);
        UUID row = syncedRow(loan, loan.riverbank(), "2026-12-24", "-" + WEEKLY, "BOAT FINANCE");

        ApiResponse linked = link(loan, row, LocalDate.parse("2026-12-24"), "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("the 24th's own payment, once").hasSize(3);
        assertThat(debtBalance(loan))
                .as("exactly the three payments, by the debt's own arithmetic")
                .isEqualByComparingTo(twinBalance(loan, "10000.00", "300.00", "CAR_LOAN"));
        assertThat(payments(loan))
                .as("the 24th's payment names its own row")
                .anySatisfy(
                        paid -> {
                            assertThat(paid.get("due_date").toString()).isEqualTo("2026-12-24");
                            assertThat(paid.get("plan_link_transaction_id")).isEqualTo(row);
                        });
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo("-200.00");
    }

    /** 17 December ticked paid from the account, with the debt box: its own row and payment. */
    private void paidFromTheAccountOnThe17th(Loan loan) {
        ApiResponse ticked =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\","
                                                + "\"paidDate\":\"2026-12-17\","
                                                + "\"requireTransaction\":true,"
                                                + "\"recordDebtPayment\":true}")
                                        .formatted(loan.riverbank()));
        assertThat(ticked.status()).as(ticked.body()).isEqualTo(200);
        assertThat(payments(loan)).hasSize(1);
    }

    @Test
    void item2_a_paid_from_tick_then_its_bank_row_linked_to_the_next_date_is_asked_about() {
        Loan loan = fortnightly();
        paidFromTheAccountOnThe17th(loan);
        BigDecimal owed = debtBalance(loan);
        // The bank's own row for the same money, a day later, linked to the next date.
        UUID row = jdbcRow(loan, "2026-12-18");

        ApiResponse linked =
                loan.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"2026-12-31\"}"
                                        .formatted(loan.bill()));

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentRecorded\":false");
        assertThat(payments(loan)).as("asked, never twice").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        askedAbout(loan, LocalDate.parse("2026-12-31"), "418.20", "2026-12-17");

        // "Yes, that was it": the loan keeps its one payment, and the question is spent.
        JsonNode ask = claimAsk(loan, LocalDate.parse("2026-12-31"));
        ApiResponse same =
                loan.owner()
                        .post(
                                "/api/bill-matches/claims/"
                                        + ask.get("occurrenceId").asString()
                                        + "/yes",
                                "{\"paymentId\":\"%s\"}"
                                        .formatted(ask.get("paymentId").asString()));
        assertThat(same.status()).as(same.body()).isIn(200, 204);
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("claimAsks"))
                .isEmpty();
    }

    @Test
    void item2_with_the_box_ticked_the_note_says_so_and_a_second_is_only_on_purpose() {
        Loan loan = fortnightly();
        paidFromTheAccountOnThe17th(loan);
        BigDecimal owed = debtBalance(loan);
        UUID row = jdbcRow(loan, "2026-12-18");

        JsonNode note = null;
        for (JsonNode each :
                JSON.readTree(
                                loan.owner()
                                        .get("/api/transactions/" + row + "/plan-candidates")
                                        .body())
                        .get("bills")) {
            if (each.get("dueDate").asString().equals("2026-12-31")) {
                note = each.get("existingPayment");
            }
        }
        assertThat(note).as("the box starts unticked beside the tick's payment").isNotNull();
        assertThat(new BigDecimal(note.get("amount").asString())).isEqualByComparingTo("418.20");
        assertThat(note.get("date").asString()).isEqualTo("2026-12-17");

        ApiResponse second =
                loan.owner()
                        .post(
                                "/api/transactions/" + row + "/plan-link",
                                ("{\"billId\":\"%s\",\"dueDate\":\"2026-12-31\","
                                                + "\"recordDebtPayment\":true,\"secondDebtPayment\":true}")
                                        .formatted(loan.bill()));

        assertThat(second.body()).contains("\"debtPaymentRecorded\":true");
        assertThat(payments(loan)).as("the person said it is another payment").hasSize(2);
        assertThat(debtBalance(loan)).isLessThan(owed);
    }

    @Test
    void item3_no_on_the_question_records_the_bank_payment_once() {
        Loan loan = autoFinLoan();
        UUID row = autoFinPay(loan);
        typedOnTheLoan(loan);
        assertThat(linkFar(loan, row, ",\"recordDebtPayment\":true").status()).isEqualTo(200);
        JsonNode ask = claimAsk(loan, JAN_7);

        ApiResponse another =
                loan.owner()
                        .post(
                                "/api/bill-matches/claims/"
                                        + ask.get("occurrenceId").asString()
                                        + "/no",
                                "{}");

        assertThat(another.status()).as(another.body()).isIn(200, 201, 204);
        assertThat(payments(loan)).as("the typed one, and the bank's").hasSize(2);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/bill-matches/claims/"
                                                + ask.get("occurrenceId").asString()
                                                + "/no",
                                        "{}")
                                .status())
                .as("a repeat is the same answer")
                .isIn(200, 201, 204);
        assertThat(payments(loan)).hasSize(2);
    }

    @Test
    void item4_the_weak_no_claim_question_names_the_typed_payment_and_yes_pays_nothing() {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID riverbank = createAccount(owner, "Riverbank Checking", null);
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
                                "SELECT household_id FROM accounts WHERE id = ?",
                                UUID.class,
                                riverbank),
                        riverbank,
                        bill,
                        debt);
        ApiResponse typed =
                owner.post(
                        "/api/debts/" + debt + "/payments",
                        "{\"paidDate\":\"2026-12-18\",\"amount\":\"500.00\"}");
        assertThat(typed.status()).isEqualTo(201);
        BigDecimal owed = debtBalance(loan);
        UUID row = syncedRow(loan, riverbank, "2026-12-19", "-500.00", "TRUCK FINANCE");
        assertThat(
                        owner.post(
                                        "/api/transactions/" + row + "/plan-link",
                                        "{\"billId\":\"%s\",\"dueDate\":\"2027-02-01\"}"
                                                .formatted(bill))
                                .status())
                .isEqualTo(200);
        LocalDate feb1 = LocalDate.parse("2027-02-01");
        askedAbout(loan, feb1, "500.00", "2026-12-18");
        assertThat(JSON.readTree(owner.get("/api/bill-matches").body()).get("heldAsks"))
                .as("the backstop's Record it? is not asked beside it")
                .isEmpty();
        JsonNode ask = claimAsk(loan, feb1);

        ApiResponse same =
                owner.post(
                        "/api/bill-matches/claims/" + ask.get("occurrenceId").asString() + "/yes",
                        "{\"paymentId\":\"%s\"}".formatted(typed.stringField("id")));

        assertThat(same.status()).as(same.body()).isIn(200, 204);
        assertThat(payments(loan)).as("the typed one was it").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(JSON.readTree(owner.get("/api/bill-matches").body()).get("claimAsks")).isEmpty();
        assertThat(JSON.readTree(owner.get("/api/bill-matches").body()).get("heldAsks")).isEmpty();
    }

    @Test
    void item5_a_retried_bank_row_mark_paid_the_loan_already_had_answers_as_before() {
        Loan loan = autoFinLoan();
        autoFinPay(loan);
        typedOnTheLoan(loan);
        JsonNode candidates =
                JSON.readTree(
                                loan.owner()
                                        .post(
                                                "/api/bank-candidates",
                                                ("{\"legs\":[{\"accountId\":\"%s\",\"amount\":"
                                                                + "\"-852.40\",\"date\":\"2026-12-25\"}]}")
                                                        .formatted(loan.riverbank()))
                                        .body())
                        .get("legs")
                        .get(0)
                        .get("candidates");
        String token = candidates.get(0).get("token").asString();
        String body =
                ("{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"actualAmount\":"
                                + "\"852.40\",\"paidDate\":\"2026-12-25\",\"bankMatchToken\":"
                                + "\"%s\",\"recordDebtPayment\":true}")
                        .formatted(loan.riverbank(), token);
        String path = "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24;

        ApiResponse first = loan.owner().put(path, body);
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(first.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");

        ApiResponse retried = loan.owner().put(path, body);

        assertThat(retried.status())
                .as("a retry without its key: " + retried.body())
                .isEqualTo(200);
        assertThat(payments(loan)).hasSize(1);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .isEqualByComparingTo(AFTER_THE_ROW);
    }

    // ------------------------------------------------ round 5: claims stored at write time

    /** A bill whose bank rows the sync's matcher marks by name, starting on {@code start}. */
    private Loan namedLoan(String schedule, String amount, String start, String payee) {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(Instant.parse("2026-12-01T12:00:00Z"));
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        ("{\"name\":\"Boat loan\",\"expectedAmount\":\"%s\","
                                                        + "\"schedule\":%s,\"startDate\":\"%s\"}")
                                                .formatted(amount, schedule, start))
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Boat loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"10000.00","balanceDate":"2026-12-01","apr":"6",
                                         "minimumPayment":"%s","billId":"%s"}
                                        """
                                                .formatted(amount, bill))
                                .stringField("id"));
        assertThat(
                        owner.put(
                                        "/api/bills/" + bill + "/statement-names",
                                        "{\"names\":[{\"matchText\":\"%s\"}]}".formatted(payee))
                                .status())
                .isEqualTo(200);
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        return new Loan(
                owner,
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, checking),
                checking,
                bill,
                debt);
    }

    /** Weekly on Thursdays from 17 December: the 17th, the 24th, the 31st. */
    private Loan weeklyFromThe17th() {
        return namedLoan(
                "{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"THURSDAY\"}",
                WEEKLY,
                "2026-12-17",
                "BOAT FINANCE");
    }

    /** Every other Thursday from 17 December: the 17th, then the 31st. */
    private Loan fortnightlyFromThe17th() {
        return namedLoan(
                "{\"kind\":\"FORTNIGHTLY\",\"dayOfWeek\":\"THURSDAY\",\"anchorDate\":\"2026-12-17\"}",
                WEEKLY,
                "2026-12-17",
                "BOAT FINANCE");
    }

    private ApiResponse typedOn(Loan loan, String date, String extra) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"%s\"%s}".formatted(date, WEEKLY, extra));
    }

    private JsonNode preview(Loan loan, String date) {
        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"%s\",\"paidDate\":\"%s\"}".formatted(WEEKLY, date));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        return JSON.readTree(preview.body());
    }

    private Map<String, Object> claimOf(ApiResponse typed) {
        return jdbc.queryForMap(
                "SELECT claimed_due_date, claim_decided FROM debt_payments WHERE id = ?",
                UUID.fromString(typed.stringField("id")));
    }

    /** The 17th paid by its own bank row, which the matcher marks and the loan takes. */
    private UUID the17thPaidByItsRow(Loan loan) {
        UUID r0 = syncedRow(loan, loan.riverbank(), "2026-12-17", "-" + WEEKLY, "BOAT FINANCE");
        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-17"))
                                .get("status")
                                .asString())
                .isEqualTo("PAID");
        assertThat(payments(loan)).hasSize(1);
        return r0;
    }

    /** The oracle: exactly the two real payments on the loan, by the debt's own arithmetic. */
    private void twoRealPaymentsOnTheLoan(Loan loan) {
        assertThat(payments(loan)).as("one payment per real payment").hasSize(2);
        assertThat(debtBalance(loan))
                .isEqualByComparingTo(twinBalance(loan, "10000.00", WEEKLY, "CAR_LOAN"));
    }

    private boolean held(Loan loan, String due) {
        return jdbc.queryForObject(
                "SELECT debt_payment_held FROM bill_occurrences WHERE bill_id = ? AND due_date = ?",
                Boolean.class,
                loan.bill(),
                LocalDate.parse(due));
    }

    /**
     * The Medium of round 5, weekly: the 24th's installment paid early on the 20th and typed on the
     * loan. The 17th, nearest, is already paid by its row, so the claim is the one date open near
     * it, the 24th, stored as it is written; the 24th's own bank row then finds it and logs
     * nothing.
     */
    private ApiResponse theWeekliesEarlyPaymentTyped(Loan loan) {
        JsonNode asked = preview(loan, "2026-12-20");
        assertThat(asked.get("paidByItsBill").get("dueDate").asString())
                .as("the form says the bank already paid the 17th")
                .isEqualTo("2026-12-17");
        assertThat(asked.get("billDatesNear"))
                .as("one date open near it: nothing to ask")
                .isEmpty();
        ApiResponse typed = typedOn(loan, "2026-12-20", ",\"confirmSecondPayment\":true");
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        assertThat(claimOf(typed))
                .containsEntry("claimed_due_date", java.sql.Date.valueOf("2026-12-24"))
                .containsEntry("claim_decided", true);
        return typed;
    }

    @Test
    void r5_weekly_paid_early_and_typed_the_next_rows_automatic_mark_pays_nothing_twice() {
        Loan loan = weeklyFromThe17th();
        the17thPaidByItsRow(loan);
        theWeekliesEarlyPaymentTyped(loan);

        UUID r2 = syncedRow(loan, loan.riverbank(), "2026-12-22", "-" + WEEKLY, "BOAT FINANCE");

        JsonNode dec24 = occurrence(loan, "2026-12", LocalDate.parse("2026-12-24"));
        assertThat(dec24.get("status").asString()).isEqualTo("PAID");
        assertThat(dec24.get("transactionId").asString()).isEqualTo(r2.toString());
        twoRealPaymentsOnTheLoan(loan);
        assertThat(held(loan, "2026-12-24"))
                .as("held for the typed payment, so deleting it records the bank's")
                .isTrue();
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("the two bank rows, once each")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void r5_weekly_paid_early_and_typed_the_next_rows_hand_link_pays_nothing_twice() {
        Loan loan = weeklyFromThe17th();
        the17thPaidByItsRow(loan);
        theWeekliesEarlyPaymentTyped(loan);
        UUID r2 = jdbcRowOf(loan, "2026-12-22", WEEKLY);

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-24"), ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        twoRealPaymentsOnTheLoan(loan);
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo("-500.00");
    }

    /**
     * The Medium, fortnightly: the 31st's installment paid a week early, on the 24th. The only date
     * in its window is the 17th, already paid, so it claims none as it is written, and the form
     * asks "Is this the 31 December payment?" of the first open date after it.
     */
    private ApiResponse theFortnightliesEarlyPaymentTyped(Loan loan, String answer) {
        JsonNode asked = preview(loan, "2026-12-24");
        assertThat(asked.get("possibleDueDate").asString())
                .as("Is this the 31 December payment?")
                .isEqualTo("2026-12-31");
        ApiResponse typed = typedOn(loan, "2026-12-24", ",\"confirmSecondPayment\":true" + answer);
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        return typed;
    }

    @Test
    void r5_fortnightly_paid_early_answered_yes_the_next_rows_automatic_mark_pays_nothing_twice() {
        Loan loan = fortnightlyFromThe17th();
        the17thPaidByItsRow(loan);
        ApiResponse typed =
                theFortnightliesEarlyPaymentTyped(loan, ",\"billDueDate\":\"2026-12-31\"");
        assertThat(claimOf(typed))
                .containsEntry("claimed_due_date", java.sql.Date.valueOf("2026-12-31"));

        UUID r2 = syncedRow(loan, loan.riverbank(), "2026-12-28", "-" + WEEKLY, "BOAT FINANCE");

        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-31"))
                                .get("transactionId")
                                .asString())
                .isEqualTo(r2.toString());
        twoRealPaymentsOnTheLoan(loan);
        assertThat(JSON.readTree(loan.owner().get("/api/bill-matches").body()).get("claimAsks"))
                .as("the person already said")
                .isEmpty();
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo("-500.00");
    }

    @Test
    void r5_fortnightly_paid_early_and_not_answered_the_next_rows_automatic_mark_asks() {
        Loan loan = fortnightlyFromThe17th();
        the17thPaidByItsRow(loan);
        ApiResponse typed = theFortnightliesEarlyPaymentTyped(loan, "");
        assertThat(claimOf(typed))
                .as("no date open near it: it claims none, decided")
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", true);

        syncedRow(loan, loan.riverbank(), "2026-12-28", "-" + WEEKLY, "BOAT FINANCE");

        twoRealPaymentsOnTheLoan(loan);
        askedAbout(loan, LocalDate.parse("2026-12-31"), WEEKLY, "2026-12-24");
        assertThat(accountBalance(loan.owner(), loan.riverbank())).isEqualByComparingTo("-500.00");
    }

    @Test
    void r5_fortnightly_paid_early_and_not_answered_a_ticked_hand_link_asks_and_says_so() {
        Loan loan = fortnightlyFromThe17th();
        the17thPaidByItsRow(loan);
        theFortnightliesEarlyPaymentTyped(loan, "");
        UUID r2 = jdbcRowOf(loan, "2026-12-28", WEEKLY);
        JsonNode bill = candidateBill(loan, r2, "2026-12-31");
        assertThat(bill.get("existingPayment").get("mayBe").asBoolean())
                .as("This may already be on the loan")
                .isTrue();

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        twoRealPaymentsOnTheLoan(loan);
        askedAbout(loan, LocalDate.parse("2026-12-31"), WEEKLY, "2026-12-24");
    }

    @Test
    void r5_fortnightly_answered_yes_a_hand_link_says_already_logged_and_never_may_be() {
        Loan loan = fortnightlyFromThe17th();
        the17thPaidByItsRow(loan);
        theFortnightliesEarlyPaymentTyped(loan, ",\"billDueDate\":\"2026-12-31\"");
        UUID r2 = jdbcRowOf(loan, "2026-12-28", WEEKLY);
        JsonNode bill = candidateBill(loan, r2, "2026-12-31");
        assertThat(bill.get("existingPayment").has("mayBe"))
                .as("known to be on the loan: the box starts unticked")
                .isFalse();

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        twoRealPaymentsOnTheLoan(loan);
    }

    @Test
    void r5_two_dates_open_near_a_typed_payment_and_no_answer_every_link_asks() {
        // Weekly from the 17th, nothing paid: the 20th is near the 17th and the 24th, both open.
        Loan loan = weeklyFromThe17th();
        assertThat(preview(loan, "2026-12-20").get("billDatesNear").toString())
                .as("Which bill date is this for?")
                .isEqualTo("[\"2026-12-17\",\"2026-12-24\"]");
        ApiResponse typed = typedOn(loan, "2026-12-20", "");
        assertThat(claimOf(typed)).containsEntry("claim_decided", false);
        UUID r1 = jdbcRowOf(loan, "2026-12-24", "310.00");

        ApiResponse linked = link(loan, r1, LocalDate.parse("2026-12-24"), "");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        assertThat(payments(loan)).as("never paid silently").hasSize(1);
        askedAbout(loan, LocalDate.parse("2026-12-24"), WEEKLY, "2026-12-20");
    }

    @Test
    void r5_a_legacy_payment_with_no_claim_is_asked_about_never_paid_or_skipped_silently() {
        // A payment from before V100: no claim, undecided, as the migration leaves every one.
        Loan loan = weeklyFromThe17th();
        ApiResponse typed = typedOn(loan, "2026-12-18", ",\"billDueDate\":\"2026-12-17\"");
        jdbc.update(
                "UPDATE debt_payments SET claimed_due_date = NULL, claim_decided = false WHERE id = ?",
                UUID.fromString(typed.stringField("id")));
        BigDecimal owed = debtBalance(loan);

        // Its window holds the 17th, at another amount and four days from the row: still asked.
        UUID far = jdbcRowOf(loan, "2026-12-22", "310.00");
        ApiResponse linked =
                link(loan, far, LocalDate.parse("2026-12-17"), ",\"recordDebtPayment\":true");
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        askedAbout(loan, LocalDate.parse("2026-12-17"), WEEKLY, "2026-12-18");

        // Linked to the 31st, outside its window, by a row a day from it at its amount: asked.
        UUID near = jdbcRowOf(loan, "2026-12-19", WEEKLY);
        ApiResponse weak =
                link(loan, near, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");
        assertThat(weak.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        askedAbout(loan, LocalDate.parse("2026-12-31"), WEEKLY, "2026-12-18");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
    }

    @Test
    void r5_yes_claims_a_date_months_from_the_typed_payment() {
        // The weak question can be about a link far from the payment: Yes must still claim it.
        Loan loan = weeklyFromThe17th();
        ApiResponse typed = typedOn(loan, "2026-12-18", ",\"billDueDate\":\"2026-12-17\"");
        jdbc.update(
                "UPDATE debt_payments SET claimed_due_date = NULL, claim_decided = false WHERE id = ?",
                UUID.fromString(typed.stringField("id")));
        UUID row = jdbcRowOf(loan, "2026-12-19", WEEKLY);
        LocalDate far = LocalDate.parse("2027-03-04");
        assertThat(link(loan, row, far, "").status()).isEqualTo(200);
        JsonNode ask = claimAsk(loan, far);

        ApiResponse yes =
                loan.owner()
                        .post(
                                "/api/bill-matches/claims/"
                                        + ask.get("occurrenceId").asString()
                                        + "/yes",
                                "{\"paymentId\":\"%s\"}".formatted(typed.stringField("id")));

        assertThat(yes.status()).as(yes.body()).isIn(200, 204);
        assertThat(claimOf(typed)).containsEntry("claimed_due_date", java.sql.Date.valueOf(far));
        assertThat(payments(loan)).as("the typed one was it").hasSize(1);
    }

    // ------------------------------------------------------------------------------- round 6

    /** The 17th's own row linked with the debt box unticked: the bill paid, the loan not. */
    private void the17thsRowLeftTheLoanAsItWas(Loan loan) {
        UUID r0 = jdbcRowOf(loan, "2026-12-17", WEEKLY);
        ApiResponse linked =
                link(loan, r0, LocalDate.parse("2026-12-17"), ",\"recordDebtPayment\":false");
        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(payments(loan)).as("the person left the loan as it was").isEmpty();
    }

    @Test
    void r6_a_late_installment_typed_after_its_row_left_the_loan_is_asked_never_the_next_one() {
        // Fortnightly: the 17th paid by its row with the loan left as it was, then the 17th's
        // installment typed late, on the 27th. The 17th is still owed, so it is a candidate beside
        // the 31st: the form asks, and an unanswered payment claims neither.
        Loan loan = fortnightlyFromThe17th();
        the17thsRowLeftTheLoanAsItWas(loan);
        assertThat(preview(loan, "2026-12-27").get("billDatesNear").toString())
                .as("Which bill date is this for?")
                .isEqualTo("[\"2026-12-31\",\"2026-12-17\"]");
        ApiResponse typed = typedOn(loan, "2026-12-27", "");
        assertThat(claimOf(typed))
                .as("never the 31st silently")
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", false);

        syncedRow(loan, loan.riverbank(), "2026-12-28", "-" + WEEKLY, "BOAT FINANCE");

        assertThat(payments(loan)).as("the 31st's row may be the typed one: asked").hasSize(1);
        askedAbout(loan, LocalDate.parse("2026-12-31"), WEEKLY, "2026-12-27");
    }

    @Test
    void r6_a_late_installment_answered_as_the_17th_lets_the_31st_reach_the_loan() {
        Loan loan = fortnightlyFromThe17th();
        the17thsRowLeftTheLoanAsItWas(loan);
        ApiResponse typed = typedOn(loan, "2026-12-27", ",\"billDueDate\":\"2026-12-17\"");
        assertThat(claimOf(typed))
                .containsEntry("claimed_due_date", java.sql.Date.valueOf("2026-12-17"));

        UUID r2 = syncedRow(loan, loan.riverbank(), "2026-12-28", "-" + WEEKLY, "BOAT FINANCE");

        assertThat(
                        occurrence(loan, "2026-12", LocalDate.parse("2026-12-31"))
                                .get("transactionId")
                                .asString())
                .isEqualTo(r2.toString());
        twoRealPaymentsOnTheLoan(loan);
        assertThat(accountBalance(loan.owner(), loan.riverbank()))
                .as("the two bank rows, once each")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void r6_a_bare_tick_then_the_payment_typed_on_the_debt_is_asked_and_kept_when_answered() {
        // The one date owed near it already shows paid, so the next one is offered beside it
        // (round 7); answered, the claim is the ticked date.
        Loan loan = fortnightlyFromThe17th();
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-17",
                                        "{\"status\":\"PAID\"}")
                                .status())
                .isEqualTo(200);
        assertThat(preview(loan, "2026-12-17").get("billDatesNear").toString())
                .isEqualTo("[\"2026-12-17\",\"2026-12-31\"]");

        ApiResponse typed = typedOn(loan, "2026-12-17", ",\"billDueDate\":\"2026-12-17\"");

        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        assertThat(claimOf(typed))
                .containsEntry("claimed_due_date", java.sql.Date.valueOf("2026-12-17"));
    }

    // ------------------------------------------------------------------------------- round 7

    /**
     * The 17th paid by its row with the loan left as it was (the person's No), then the 31st's
     * installment paid a week early, on the 23rd, and typed on the loan. The 17th is the only date
     * owed near it and it shows paid, so the 31st is offered beside it.
     */
    private ApiResponse theNextPaidEarlyAfterANo(Loan loan, String answer) {
        the17thsRowLeftTheLoanAsItWas(loan);
        assertThat(preview(loan, "2026-12-23").get("billDatesNear").toString())
                .as("Which bill date is this for?")
                .isEqualTo("[\"2026-12-17\",\"2026-12-31\"]");
        ApiResponse typed = typedOn(loan, "2026-12-23", answer);
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        return typed;
    }

    @Test
    void
            r7_an_early_payment_after_a_no_is_never_claimed_for_the_paid_date_alone_and_the_link_asks() {
        Loan loan = fortnightlyFromThe17th();
        ApiResponse typed = theNextPaidEarlyAfterANo(loan, "");
        assertThat(claimOf(typed))
                .as("undecided, never the 17th silently")
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", false);
        // The bank's row for it, four days on: neither near enough nor the same day.
        UUID r2 = jdbcRowOf(loan, "2026-12-27", WEEKLY);

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        assertThat(payments(loan)).as("the earlier No stands, and nothing twice").hasSize(1);
        assertThat(debtBalance(loan))
                .isEqualByComparingTo(twinBalance(loan, "10000.00", WEEKLY, "CAR_LOAN"));
        askedAbout(loan, LocalDate.parse("2026-12-31"), WEEKLY, "2026-12-23");
    }

    @Test
    void r7_an_early_payment_after_a_no_answered_as_the_31st_is_its_only_payment() {
        Loan loan = fortnightlyFromThe17th();
        theNextPaidEarlyAfterANo(loan, ",\"billDueDate\":\"2026-12-31\"");
        UUID r2 = jdbcRowOf(loan, "2026-12-27", WEEKLY);

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan))
                .isEqualByComparingTo(twinBalance(loan, "10000.00", WEEKLY, "CAR_LOAN"));
    }

    @Test
    void r7_an_early_payment_after_a_no_answered_as_the_17th_lets_the_31st_pay_too() {
        Loan loan = fortnightlyFromThe17th();
        theNextPaidEarlyAfterANo(loan, ",\"billDueDate\":\"2026-12-17\"");
        UUID r2 = jdbcRowOf(loan, "2026-12-27", WEEKLY);

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-31"), ",\"recordDebtPayment\":true");

        assertThat(linked.body()).contains("\"debtPaymentRecorded\":true");
        twoRealPaymentsOnTheLoan(loan);
    }

    @Test
    void r6_a_claim_the_bills_new_schedule_no_longer_has_is_asked_about_never_paid_twice() {
        // The 24th claimed as it was written; then the bill moves to Fridays (the 18th, the 25th).
        // The stored claim is not rewritten: it reads as undecided, so the 25th's row asks.
        Loan loan = weeklyFromThe17th();
        the17thPaidByItsRow(loan);
        theWeekliesEarlyPaymentTyped(loan);
        long version =
                jdbc.queryForObject(
                        "SELECT version FROM bills WHERE id = ?", Long.class, loan.bill());
        ApiResponse moved =
                loan.owner()
                        .patch(
                                "/api/bills/" + loan.bill(),
                                ("{\"version\":%d,\"schedule\":{\"kind\":\"WEEKLY\","
                                                + "\"dayOfWeek\":\"FRIDAY\"}}")
                                        .formatted(version));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/2026-12-18",
                                        "{\"status\":\"SKIPPED\"}")
                                .status())
                .isEqualTo(200);

        UUID r2 = jdbcRowOf(loan, "2026-12-24", WEEKLY);

        ApiResponse linked =
                link(loan, r2, LocalDate.parse("2026-12-25"), ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ASKED\"");
        twoRealPaymentsOnTheLoan(loan);
        askedAbout(loan, LocalDate.parse("2026-12-25"), WEEKLY, "2026-12-20");
    }

    /** The bill's candidate for this row and date, as the row's link sheet reads it. */
    private JsonNode candidateBill(Loan loan, UUID row, String due) {
        JsonNode candidates =
                JSON.readTree(
                        loan.owner().get("/api/transactions/" + row + "/plan-candidates").body());
        for (JsonNode bill : candidates.get("bills")) {
            if (bill.get("dueDate").asString().equals(due)) {
                return bill;
            }
        }
        throw new AssertionError("no " + due + " in " + candidates);
    }

    /** A bank row for an amount out of checking that no matcher has seen: linked by hand only. */
    private UUID jdbcRowOf(Loan loan, String date, String amount) {
        UUID row = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO transactions (id, household_id, account_id, date, amount, status,
                                          external_id)
                VALUES (?, ?, ?, ?, CAST(? AS numeric), 'CLEARED', ?)
                """,
                row,
                loan.household(),
                loan.riverbank(),
                LocalDate.parse(date),
                "-" + amount,
                "sfin1:" + String.format("%064d", ++synced));
        return row;
    }
}
