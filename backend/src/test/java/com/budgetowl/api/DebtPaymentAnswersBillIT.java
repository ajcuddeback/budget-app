package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * <i>Log a payment</i> that takes the money out of an account also answers the debt's bill that
 * month (#176, G8), so the bill is not left due and paying it from Bills does not take the money
 * out a second time. One date due is answered; with two, the person says which.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtPaymentAnswersBillIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private record Loan(ApiClient owner, UUID checking, UUID bill, UUID debt) {}

    private Loan loan(String schedule) {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        "{\"name\":\"Car loan\",\"expectedAmount\":\"300.00\","
                                                + "\"schedule\":"
                                                + schedule
                                                + "}")
                                .stringField("id"));
        UUID debt =
                UUID.fromString(
                        owner.post(
                                        "/api/debts",
                                        """
                                        {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",
                                         "balance":"10000.00","balanceDate":"%s","apr":"6",
                                         "minimumPayment":"300.00","billId":"%s"}
                                        """
                                                .formatted(TODAY.withDayOfMonth(1), bill))
                                .stringField("id"));
        return new Loan(owner, checking, bill, debt);
    }

    private static ApiResponse logFromChecking(Loan loan, String extra) {
        return loan.owner()
                .post(
                        "/api/debts/" + loan.debt() + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"300.00\",\"paidFromAccountId\":\"%s\","
                                        .formatted(TODAY, loan.checking())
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

    @Test
    void logging_the_payment_marks_the_months_one_bill_date_and_undo_unmarks_it() {
        Loan loan = loan("{\"kind\":\"MONTHLY\",\"dayOfMonth\":1}");

        ApiResponse logged = logFromChecking(loan, "");

        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
        assertThat(paid(loan)).hasSize(1);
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
    void with_two_dates_due_the_person_says_which_and_the_preview_offers_them() {
        // Weekly, on the weekday of the first of the month: four or five dates in every month.
        DayOfWeek weekday = TODAY.withDayOfMonth(1).getDayOfWeek();
        Loan loan = loan("{\"kind\":\"WEEKLY\",\"dayOfWeek\":\"" + weekday + "\"}");
        LocalDate first = TODAY.with(TemporalAdjusters.firstInMonth(weekday));

        ApiResponse preview =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments/preview",
                                "{\"amount\":\"300.00\",\"paidDate\":\"%s\"}".formatted(TODAY));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        assertThat(preview.body()).contains("\"billDatesDue\":[\"" + first + "\"");

        ApiResponse unasked = logFromChecking(loan, "");
        assertThat(unasked.status()).isEqualTo(201);
        assertThat(paid(loan)).as("two dates due and none chosen: none is guessed").isEmpty();

        ApiResponse chosen = logFromChecking(loan, ",\"billDueDate\":\"" + first + "\"");
        assertThat(chosen.status()).as(chosen.body()).isEqualTo(201);
        assertThat(paid(loan)).hasSize(1);
        assertThat(paid(loan).getFirst().get("due_date").toString()).isEqualTo(first.toString());
    }
}
