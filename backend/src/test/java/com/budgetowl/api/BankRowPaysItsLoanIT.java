package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.BankRowsWritten;
import com.budgetowl.billmatch.service.BillAutoMark;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
            "PlanLinkService#movePayment",
            "PlanLinkService#recordMissingDebtPayment",
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean)"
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
        JsonNode dec24 = occurrence(loan, "2026-12", DEC_24);
        assertThat(dec24.get("belongsOn").isNull()).isTrue();
        assertThat(dec24.get("debtNotPaidDown").asBoolean()).isFalse();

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
    void saying_no_to_the_debt_box_stands_and_the_bills_screen_offers_to_record_it_once() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autopayplus(loan);

        ApiResponse linked = link(loan, row, DEC_24, ",\"recordDebtPayment\":false");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(payments(loan)).as("the person said no").isEmpty();
        assertThat(occurrence(loan, "2026-12", DEC_24).get("debtNotPaidDown").asBoolean())
                .as("the date says the loan was not paid down")
                .isTrue();

        ApiResponse recorded =
                loan.owner()
                        .post(
                                "/api/bills/"
                                        + loan.bill()
                                        + "/occurrences/"
                                        + DEC_24
                                        + "/debt-payment",
                                "{}");

        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);
        assertThat(payments(loan)).hasSize(1);
        assertThat((BigDecimal) payments(loan).getFirst().get("amount"))
                .isEqualByComparingTo("886.79");
        assertThat(debtBalance(loan)).isLessThan(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("debtNotPaidDown").asBoolean())
                .isFalse();
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + DEC_24
                                                + "/debt-payment",
                                        "{}")
                                .status())
                .as("never twice")
                .isEqualTo(409);
        assertThat(payments(loan)).hasSize(1);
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

    @Test
    void the_owners_state_offers_to_move_the_payment_to_dec_24_and_the_move_pays_the_loan_once() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = theOwnersState(loan);

        JsonNode jan7 = occurrence(loan, "2027-01", JAN_7);
        assertThat(jan7.get("belongsOn").asString())
                .as("the screen notices the payment belongs a day before it, not two weeks ahead")
                .isEqualTo("2026-12-24");
        assertThat(jan7.get("debtNotPaidDown").asBoolean())
                .as("one offer at a time: moving it records the payment")
                .isFalse();

        ApiResponse moved =
                loan.owner()
                        .post(
                                "/api/bills/" + loan.bill() + "/occurrences/" + JAN_7 + "/move",
                                "{\"to\":\"2026-12-24\"}");

        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.stringField("dueDate")).isEqualTo("2026-12-24");
        paidByTheRow(occurrence(loan, "2026-12", DEC_24), row);
        JsonNode open = occurrence(loan, "2027-01", JAN_7);
        assertThat(open.get("status").asString())
                .as("an ordinary open date again")
                .isEqualTo("DUE");
        assertThat(open.get("transactionId").isNull()).isTrue();
        assertThat(open.get("belongsOn").isNull()).isTrue();
        assertThat(payments(loan)).hasSize(1);
        assertThat(payments(loan).getFirst().get("due_date").toString()).isEqualTo("2026-12-24");
        assertThat((BigDecimal) payments(loan).getFirst().get("amount"))
                .isEqualByComparingTo("886.79");
        assertThat(debtBalance(loan)).isLessThan(owedBefore);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void the_owners_hand_fix_already_made_is_left_alone_and_never_paid_twice() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        // The SQL fix: 24 December paid and linked, nothing on the loan; then the payment typed
        // on the loan's page with no account (the money already left with the bank's row).
        assertThat(link(loan, row, DEC_24, ",\"recordDebtPayment\":false").status()).isEqualTo(200);
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"2026-12-25\",\"amount\":\"886.79\"}");
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        BigDecimal owed = debtBalance(loan);

        JsonNode dec24 = occurrence(loan, "2026-12", DEC_24);
        assertThat(dec24.get("belongsOn").isNull()).isTrue();
        assertThat(dec24.get("debtNotPaidDown").asBoolean())
                .as("the typed payment claims the date: nothing to record")
                .isFalse();
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + DEC_24
                                                + "/debt-payment",
                                        "{}")
                                .status())
                .isEqualTo(409);
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void moving_the_payment_after_it_was_typed_on_the_loan_never_records_a_second() {
        Loan loan = teslaLoan();
        UUID row = theOwnersState(loan);
        ApiResponse typed =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"2026-12-25\",\"amount\":\"886.79\"}");
        assertThat(typed.status()).as(typed.body()).isEqualTo(201);
        BigDecimal owed = debtBalance(loan);

        ApiResponse moved =
                loan.owner()
                        .post(
                                "/api/bills/" + loan.bill() + "/occurrences/" + JAN_7 + "/move",
                                "{\"to\":\"2026-12-24\"}");

        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        paidByTheRow(occurrence(loan, "2026-12", DEC_24), row);
        assertThat(payments(loan)).as("the typed one, and no other").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void a_payment_on_a_date_it_is_near_offers_no_move_and_a_viewer_cannot_move_one() {
        Household household = seedHousehold();
        clock.moveTo(Instant.parse("2026-11-29T15:00:00Z"));
        Loan loan = teslaLoanFor(household);
        UUID row = theOwnersState(loan);

        assertThat(
                        household
                                .viewer()
                                .post(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + JAN_7
                                                + "/move",
                                        "{\"to\":\"2026-12-24\"}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        loan.owner()
                                .post(
                                        "/api/bills/"
                                                + loan.bill()
                                                + "/occurrences/"
                                                + JAN_7
                                                + "/move",
                                        "{\"to\":\"2027-01-07\"}")
                                .status())
                .as("the same date")
                .isEqualTo(400);
        assertThat(occurrence(loan, "2027-01", JAN_7).get("transactionId").asString())
                .isEqualTo(row.toString());
    }

    /** {@link #teslaLoan} for a household already seeded (a viewer is needed). */
    private Loan teslaLoanFor(Household household) {
        ApiClient owner = household.owner();
        UUID sofi = createAccount(owner, "SoFi Checking", null);
        ApiResponse made =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Tesla Loan","expectedAmount":"441.90","schedule":
                         {"kind":"FORTNIGHTLY","dayOfWeek":"THURSDAY","anchorDate":"2026-12-24"}}
                        """);
        UUID bill = UUID.fromString(made.stringField("id"));
        ApiResponse debt =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Tesla Loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                         "balance":"30000.00","balanceDate":"2026-11-29","apr":"6",
                         "minimumPayment":"957.45","billId":"%s"}
                        """
                                .formatted(bill));
        clock.moveTo(Instant.parse("2026-12-28T04:35:00Z"));
        UUID householdId =
                jdbc.queryForObject(
                        "SELECT household_id FROM accounts WHERE id = ?", UUID.class, sofi);
        return new Loan(owner, householdId, sofi, bill, UUID.fromString(debt.stringField("id")));
    }
}
