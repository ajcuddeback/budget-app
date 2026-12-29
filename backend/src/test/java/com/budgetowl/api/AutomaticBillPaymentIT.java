package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A bill Nightjar Budget marks paid on its own pays down the debt behind it, when it can be sure
 * (#176, G1 and AG2), and never when a person may already have logged that payment.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"PlanLinkService#detach"},
        writers = {com.budgetowl.planlink.service.PlanLinkService.class})
class AutomaticBillPaymentIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static LocalDate due() {
        return today().getDayOfMonth() <= 28 ? today() : today().withDayOfMonth(28);
    }

    private record Loan(ApiClient owner, UUID checking, UUID bill, UUID debt) {}

    private Loan loan() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID bill =
                UUID.fromString(
                        owner.post(
                                        "/api/bills",
                                        """
                                        {"name":"Car loan","expectedAmount":"300.00",
                                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                                        """
                                                .formatted(due().getDayOfMonth()))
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
                                                .formatted(due().withDayOfMonth(1), bill))
                                .stringField("id"));
        return new Loan(owner, checking, bill, debt);
    }

    private static UUID charge(Loan loan, String payee) {
        ApiResponse created =
                loan.owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-300.00\","
                                                .formatted(loan.checking(), due())
                                        + "\"payeeName\":\""
                                        + payee
                                        + "\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static long payments(Loan loan) {
        return loan.owner()
                .get("/api/debts/" + loan.debt() + "/payments")
                .numberField("totalElements");
    }

    private static BigDecimal balance(Loan loan) {
        return new BigDecimal(loan.owner().get("/api/debts/" + loan.debt()).stringField("balance"));
    }

    @Test
    void a_charge_rule_that_marks_the_bill_pays_down_the_loan() {
        Loan loan = loan();
        // The first payment attached by hand, remembering the rule; then taken off again.
        UUID first = charge(loan, "Ally Auto");
        ApiResponse attached =
                loan.owner()
                        .post(
                                "/api/transactions/" + first + "/plan-link",
                                "{\"billId\":\"%s\",\"dueDate\":\"%s\",\"rememberRule\":true}"
                                        .formatted(loan.bill(), due()));
        assertThat(attached.status()).as(attached.body()).isEqualTo(200);
        assertThat(loan.owner().delete("/api/transactions/" + first + "/plan-link").status())
                .isEqualTo(204);
        assertThat(loan.owner().delete("/api/transactions/" + first).status()).isEqualTo(204);
        BigDecimal before = balance(loan);

        UUID next = charge(loan, "Ally Auto");

        assertThat(payments(loan))
                .as("the rule marked the bill and logged the payment")
                .isEqualTo(1);
        assertThat(balance(loan)).isLessThan(before);
        // Detaching the row takes back exactly what the mark logged.
        assertThat(loan.owner().delete("/api/transactions/" + next + "/plan-link").status())
                .isEqualTo(204);
        assertThat(payments(loan)).isZero();
        assertThat(balance(loan)).isEqualByComparingTo(before);
    }

    @Test
    void a_payment_already_logged_that_month_is_never_logged_again() {
        Loan loan = loan();
        ApiResponse byHand =
                loan.owner()
                        .post(
                                "/api/debts/" + loan.debt() + "/payments",
                                "{\"paidDate\":\"%s\",\"amount\":\"300.00\"}".formatted(due()));
        assertThat(byHand.status()).as(byHand.body()).isEqualTo(201);
        ApiResponse named =
                loan.owner()
                        .put(
                                "/api/bills/" + loan.bill() + "/statement-names",
                                "{\"names\":[{\"matchText\":\"ALLY AUTO\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);

        charge(loan, "ALLY AUTO PMT");

        assertThat(payments(loan)).as("the one the person logged, and no second").isEqualTo(1);
    }
}
