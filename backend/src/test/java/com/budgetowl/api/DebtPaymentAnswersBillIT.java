package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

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

/**
 * <i>Log a payment</i> that takes the money out of an account also answers the debt's bill that
 * month (#176, G8), so the bill is not left due and paying it from Bills does not take the money
 * out a second time. One date due is answered; with two and none near the payment, the person says
 * which; with one near, the window rule ({@code BillClaims}) answers the nearest.
 *
 * <p>The household's day is fixed at <b>Sunday 20 September 2026</b>: which bill date is near a
 * payment depends on the date, so a test on the real calendar passes on some days and fails on
 * others (it failed on 26 December, two days before a Tuesday the weekly bill was due).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
class DebtPaymentAnswersBillIT extends ApiTestBase {

    private static final Instant SUNDAY_20_SEPTEMBER = Instant.parse("2026-09-20T12:00:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-09-20");

    @Autowired private ReportTestBase.MovableClock clock;

    @BeforeEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    private record Loan(ApiClient owner, UUID checking, UUID bill, UUID debt) {}

    /** Members are invited at the real time, then the household's day is 20 September 2026. */
    private Loan loan(String schedule, String startDate) {
        ApiClient owner = seedHousehold().owner();
        clock.moveTo(SUNDAY_20_SEPTEMBER);
        UUID checking = createAccount(owner, "Checking", null);
        ApiResponse madeBill =
                owner.post(
                        "/api/bills",
                        "{\"name\":\"Car loan\",\"expectedAmount\":\"300.00\",\"schedule\":"
                                + schedule
                                + (startDate == null ? "" : ",\"startDate\":\"" + startDate + "\"")
                                + "}");
        assertThat(madeBill.status()).as(madeBill.body()).isEqualTo(201);
        UUID bill = UUID.fromString(madeBill.stringField("id"));
        ApiResponse madeDebt =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                         "balance":"10000.00","balanceDate":"2026-09-01","apr":"6",
                         "minimumPayment":"300.00","billId":"%s"}
                        """
                                .formatted(bill));
        assertThat(madeDebt.status()).as(madeDebt.body()).isEqualTo(201);
        return new Loan(owner, checking, bill, UUID.fromString(madeDebt.stringField("id")));
    }

    private static ApiResponse logFromChecking(Loan loan, LocalDate paidDate, String extra) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\","
                                        .formatted(paidDate, loan.checking())
                                + "\"recordTransaction\":true"
                                + extra
                                + "}");
    }

    private List<Map<String, Object>> paid(Loan loan) {
        return jdbc.queryForList(
                "SELECT due_date, transaction_id FROM bill_occurrences"
                        + " WHERE bill_id = ? AND status = 'PAID'",
                loan.bill());
    }

    private long paymentsOn(Loan loan) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_payments WHERE debt_id = ?", Long.class, loan.debt());
    }

    @Test
    void logging_the_payment_marks_the_months_one_bill_date_and_undo_unmarks_it() {
        // Due on the 1st: no date from 10 to 25 September is near the 20th, so the month's own
        // date is answered.
        Loan loan = loan("{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}", null);

        ApiResponse logged = logFromChecking(loan, TODAY, "");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(paid(loan)).hasSize(1);
        assertThat(paid(loan).getFirst().get("due_date").toString()).isEqualTo("2026-09-01");
        assertThat(paid(loan).getFirst().get("transaction_id").toString())
                .isEqualTo(logged.stringField("transactionId"));
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("taken out once")
                .isEqualByComparingTo("-200.00");

        ApiResponse undone =
                loan.owner()
                        .delete(
                                "/api/debts/"
                                        + loan.debt()
                                        + "/payments/"
                                        + logged.stringField("id"));

        assertThat(undone.status()).isEqualTo(204);
        assertThat(paid(loan)).as("the bill is due again").isEmpty();
        assertThat(accountBalance(loan.owner(), loan.checking())).isEqualByComparingTo("100.00");
    }

    @Test
    void with_two_dates_due_and_none_near_the_person_says_which_and_the_preview_offers_them() {
        // Weekly on Tuesdays from 15 September: three dates due this month, and none from 23
        // August to 7 September, the window around a payment on the 2nd.
        Loan loan = loan("{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"TUESDAY\"}", "2026-09-15");
        LocalDate second = LocalDate.parse("2026-09-02");

        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(second));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        assertThat(preview.body())
                .contains("\"billDatesDue\":[\"2026-09-15\",\"2026-09-22\",\"2026-09-29\"]");

        ApiResponse unasked = logFromChecking(loan, second, "");
        assertThat(unasked.status()).as(unasked.body()).isEqualTo(201);
        assertThat(paid(loan)).as("two dates due and none chosen: none is guessed").isEmpty();

        ApiResponse chosen = logFromChecking(loan, second, ",\"billDueDate\":\"2026-09-15\"");
        assertThat(chosen.status()).as(chosen.body()).isEqualTo(201);
        assertThat(paid(loan)).hasSize(1);
        assertThat(paid(loan).getFirst().get("due_date").toString()).isEqualTo("2026-09-15");
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("each payment taken out once")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void with_two_dates_open_near_the_payment_none_is_guessed_and_the_answer_is_kept() {
        // Weekly on Tuesdays: the 15th is five days before the 20th, the 22nd two days after, and
        // both are still open. The claim is decided as the payment is written and never again
        // (ADR-0086, decision 14), so the server never picks between them: the preview offers both
        // and the person says which.
        Loan loan = loan("{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"TUESDAY\"}", null);

        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(TODAY));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        assertThat(preview.body()).contains("\"billDatesNear\":[\"2026-09-22\",\"2026-09-15\"]");

        ApiResponse unasked = logFromChecking(loan, TODAY, "");
        assertThat(unasked.status()).as(unasked.body()).isEqualTo(201);
        assertThat(paid(loan)).as("two dates open and none chosen: none is guessed").isEmpty();
        assertThat(claimOf(unasked))
                .as("undecided, so a bank row it may be is asked about")
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", false);

        ApiResponse chosen = logFromChecking(loan, TODAY, ",\"billDueDate\":\"2026-09-22\"");
        assertThat(chosen.status()).as(chosen.body()).isEqualTo(201);
        assertThat(paid(loan)).hasSize(1);
        assertThat(paid(loan).getFirst().get("due_date").toString()).isEqualTo("2026-09-22");
        assertThat(paid(loan).getFirst().get("transaction_id").toString())
                .isEqualTo(chosen.stringField("transactionId"));
        assertThat(paymentsOn(loan)).as("the two payments the person logged").isEqualTo(2L);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("each taken out once")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void with_one_date_open_near_the_payment_it_claims_that_one_and_keeps_it() {
        // Weekly on Tuesdays: the 15th is paid, so the 22nd is the one date open near the 20th.
        // The claim is stored as the payment is written, and paying another date later never
        // moves it (ADR-0086, decision 14).
        Loan loan = loan("{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"TUESDAY\"}", null);
        ApiResponse first = logFromChecking(loan, TODAY, ",\"billDueDate\":\"2026-09-15\"");
        assertThat(first.status()).as(first.body()).isEqualTo(201);

        ApiResponse logged = logFromChecking(loan, TODAY, "");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(claimOf(logged))
                .containsEntry("claimed_due_date", java.sql.Date.valueOf("2026-09-22"))
                .containsEntry("claim_decided", true);
        assertThat(paid(loan))
                .extracting(row -> row.get("due_date").toString())
                .containsExactlyInAnyOrder("2026-09-15", "2026-09-22");
        assertThat(paymentsOn(loan)).as("one payment for each date").isEqualTo(2L);
        assertThat(accountBalance(loan.owner(), loan.checking()))
                .as("each taken out once")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void with_no_date_open_near_the_payment_it_marks_none_rather_than_a_far_one() {
        // Weekly on Tuesdays from 8 September: the 15th, 22nd and 29th are paid, so nothing near
        // the 20th is open and the 8th is the month's one date still due. The payment claims none
        // (ADR-0086, decision 14), so it marks none: never the 8th, which it is not near.
        Loan loan = loan("{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"TUESDAY\"}", "2026-09-08");
        for (String due : List.of("2026-09-15", "2026-09-22", "2026-09-29")) {
            ApiResponse paid = logFromChecking(loan, TODAY, ",\"billDueDate\":\"" + due + "\"");
            assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        }

        ApiResponse logged = logFromChecking(loan, TODAY, "");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(claimOf(logged))
                .containsEntry("claimed_due_date", null)
                .containsEntry("claim_decided", true);
        assertThat(paid(loan))
                .extracting(row -> row.get("due_date").toString())
                .containsExactlyInAnyOrder("2026-09-15", "2026-09-22", "2026-09-29");
        assertThat(paymentsOn(loan)).isEqualTo(4L);
    }

    private Map<String, Object> claimOf(ApiResponse logged) {
        return jdbc.queryForMap(
                "SELECT claimed_due_date, claim_decided FROM debt_payments WHERE id = ?",
                UUID.fromString(logged.stringField("id")));
    }
}
