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
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean)",
            "PlanLinkService#attachToBill(UUID, UUID, UUID, LocalDate, boolean, Boolean, boolean)"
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

    // ----------------------------------------------- the security review of e4fd48dc (M1, M2, L)

    private ApiResponse recordIt(Loan loan, LocalDate due) {
        return loan.owner()
                .post("/api/bills/" + loan.bill() + "/occurrences/" + due + "/debt-payment", "{}");
    }

    private ApiResponse move(Loan loan, LocalDate from, String body) {
        return loan.owner()
                .post("/api/bills/" + loan.bill() + "/occurrences/" + from + "/move", body);
    }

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
        assertThat(occurrence(loan, "2027-01", JAN_7).get("debtNotPaidDown").asBoolean()).isFalse();
        assertThat(recordIt(loan, JAN_7).status()).isEqualTo(409);
        assertThat(payments(loan)).hasSize(1);
    }

    @Test
    void m1a_a_link_far_ahead_after_the_near_date_was_ticked_with_the_debt_box_pays_nothing() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal sofi = accountBalance(loan.owner(), loan.sofi());

        ApiResponse linked = link(loan, row, JAN_7, "");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(payments(loan)).as("the tick's own payment only").hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(sofi);
    }

    @Test
    void m1b_with_the_near_date_settled_a_far_link_offers_no_record_and_refuses_one() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        tickedWithTheDebtBox(loan);
        assertThat(link(loan, row, JAN_7, ",\"recordDebtPayment\":false").status()).isEqualTo(200);
        BigDecimal owed = debtBalance(loan);
        BigDecimal sofi = accountBalance(loan.owner(), loan.sofi());

        JsonNode jan7 = occurrence(loan, "2027-01", JAN_7);
        assertThat(jan7.get("debtNotPaidDown").asBoolean()).isFalse();
        assertThat(jan7.get("belongsOn").isNull()).as("24 December is settled").isTrue();
        assertThat(recordIt(loan, JAN_7).status()).isEqualTo(409);

        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(sofi);
    }

    @Test
    void m1b_with_the_near_date_skipped_a_far_link_offers_record_it_and_records_once() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        assertThat(
                        loan.owner()
                                .put(
                                        "/api/bills/" + loan.bill() + "/occurrences/" + DEC_24,
                                        "{\"status\":\"SKIPPED\"}")
                                .status())
                .isEqualTo(200);
        assertThat(link(loan, row, JAN_7, ",\"recordDebtPayment\":false").status()).isEqualTo(200);
        BigDecimal owed = debtBalance(loan);

        // Nothing on the loan answers this real payment, and nothing open is nearer: the one rule
        // offers Record it, whatever the distance (the re-review of 75c911d6).
        JsonNode jan7 = occurrence(loan, "2027-01", JAN_7);
        assertThat(jan7.get("belongsOn").isNull()).isTrue();
        assertThat(jan7.get("debtNotPaidDown").asBoolean()).isTrue();
        assertThat(recordIt(loan, JAN_7).status()).isEqualTo(201);
        assertThat(recordIt(loan, JAN_7).status()).isEqualTo(409);
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isLessThan(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void m1c_record_it_is_refused_while_moving_it_is_the_repair() {
        Loan loan = teslaLoan();
        BigDecimal owed = debtBalance(loan);
        theOwnersState(loan);
        assertThat(occurrence(loan, "2027-01", JAN_7).get("belongsOn").asString())
                .isEqualTo("2026-12-24");

        assertThat(recordIt(loan, JAN_7).status()).isEqualTo(409);

        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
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
        // The person can still say yes, from the date.
        assertThat(occurrence(loan, "2026-12", DEC_24).get("debtNotPaidDown").asBoolean()).isTrue();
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

    @Test
    void l2_a_move_that_asks_to_record_is_refused_and_changes_nothing() {
        Loan loan = teslaLoan();
        UUID row = theOwnersState(loan);

        ApiResponse refused =
                move(loan, JAN_7, "{\"to\":\"2026-12-24\",\"recordDebtPayment\":true}");

        assertThat(refused.status()).as(refused.body()).isEqualTo(400);
        assertThat(occurrence(loan, "2027-01", JAN_7).get("transactionId").asString())
                .isEqualTo(row.toString());
        assertThat(payments(loan)).isEmpty();
    }

    @Test
    void l5_undoing_a_move_takes_back_its_loan_payment_and_leaves_the_account() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = theOwnersState(loan);
        assertThat(move(loan, JAN_7, "{\"to\":\"2026-12-24\"}").status()).isEqualTo(200);
        assertThat(payments(loan)).hasSize(1);

        // Undo is the row's unlink.
        assertThat(loan.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isEqualTo(204);

        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
        assertThat(occurrence(loan, "2027-01", JAN_7).get("status").asString()).isEqualTo("DUE");
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void l5_undoing_record_it_by_deleting_the_payment_or_unlinking_the_row() {
        Loan loan = teslaLoan();
        BigDecimal owedBefore = debtBalance(loan);
        UUID row = autopayplus(loan);
        assertThat(link(loan, row, DEC_24, ",\"recordDebtPayment\":false").status()).isEqualTo(200);
        ApiResponse recorded = recordIt(loan, DEC_24);
        assertThat(recorded.status()).as(recorded.body()).isEqualTo(201);

        // Deleting the payment: the loan goes back, the bill stays paid, and it is offered again.
        assertThat(
                        loan.owner()
                                .delete(
                                        "/api/debts/"
                                                + loan.debt()
                                                + "/payments/"
                                                + recorded.stringField("paymentId"))
                                .status())
                .isEqualTo(204);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("PAID");
        assertThat(occurrence(loan, "2026-12", DEC_24).get("debtNotPaidDown").asBoolean()).isTrue();
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);

        // Recorded again, then the row unlinked: the payment goes with the link.
        assertThat(recordIt(loan, DEC_24).status()).isEqualTo(201);
        assertThat(loan.owner().delete("/api/transactions/" + row + "/plan-link").status())
                .isEqualTo(204);
        assertThat(payments(loan)).isEmpty();
        assertThat(debtBalance(loan)).isEqualByComparingTo(owedBefore);
        assertThat(occurrence(loan, "2026-12", DEC_24).get("status").asString()).isEqualTo("DUE");
        assertThat(accountBalance(loan.owner(), loan.sofi())).isEqualByComparingTo(AFTER_THE_ROW);
    }

    @Test
    void l3_l5_a_move_carries_a_payment_that_counted_toward_a_planned_extra() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        ApiResponse extra =
                loan.owner()
                        .post(
                                "/api/debt-plan/planned-extras",
                                "{\"month\":\"2026-12\",\"amount\":\"1000.00\",\"debtId\":\"%s\"}"
                                        .formatted(loan.debt()));
        assertThat(extra.status()).as(extra.body()).isEqualTo(201);
        UUID extraId = UUID.fromString(extra.stringField("id"));
        // Linked to 7 January with the box ticked, and 100.00 of it counted toward December's
        // planned extra (#170's correction).
        assertThat(link(loan, row, JAN_7, ",\"recordDebtPayment\":true").status()).isEqualTo(200);
        Map<String, Object> logged =
                jdbc.queryForMap(
                        "SELECT id, version FROM debt_payments WHERE debt_id = ?", loan.debt());
        ApiResponse counted =
                loan.owner()
                        .patch(
                                "/api/debts/" + loan.debt() + "/payments/" + logged.get("id"),
                                "{\"version\":%d,\"plannedExtraId\":\"%s\",\"plannedExtraPart\":\"100.00\"}"
                                        .formatted(
                                                ((Number) logged.get("version")).longValue(),
                                                extraId));
        assertThat(counted.status()).as(counted.body()).isEqualTo(200);
        BigDecimal owed = debtBalance(loan);

        ApiResponse moved = move(loan, JAN_7, "{\"to\":\"2026-12-24\"}");

        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        List<Map<String, Object>> now =
                jdbc.queryForList(
                        """
                        SELECT p.amount, p.planned_extra_id, p.planned_extra_part, o.due_date
                          FROM debt_payments p JOIN bill_occurrences o ON o.id = p.bill_occurrence_id
                         WHERE p.debt_id = ?
                        """,
                        loan.debt());
        assertThat(now).as("one payment, moved with its count").hasSize(1);
        assertThat(now.getFirst().get("due_date").toString()).isEqualTo("2026-12-24");
        assertThat(now.getFirst().get("planned_extra_id").toString()).isEqualTo(extraId.toString());
        assertThat((BigDecimal) now.getFirst().get("planned_extra_part"))
                .isEqualByComparingTo("100.00");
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
    void m1_true_to_a_far_date_after_a_tick_with_the_debt_box_links_and_says_already_logged() {
        Loan loan = teslaLoan();
        UUID row = autopayplus(loan);
        tickedWithTheDebtBox(loan);
        BigDecimal owed = debtBalance(loan);
        BigDecimal sofi = accountBalance(loan.owner(), loan.sofi());

        ApiResponse linked = linkFar(loan, row, ",\"recordDebtPayment\":true");

        assertThat(linked.status()).as(linked.body()).isEqualTo(200);
        assertThat(linked.body()).contains("\"debtPaymentSkipped\":\"ALREADY_LOGGED\"");
        assertThat(payments(loan)).hasSize(1);
        assertThat(debtBalance(loan)).isEqualByComparingTo(owed);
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
}
