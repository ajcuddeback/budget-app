package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** "This bill pays off a debt": the debt created or linked from the bill, in one save. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"BillDebts#create", "BillDebts#update", "DebtService#linkToBill"},
        writers = {
            com.budgetowl.debt.service.BillDebts.class,
            com.budgetowl.debt.service.DebtService.class
        })
class BillPaysOffDebtIT extends ApiTestBase {

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private static final String CAR_PAYMENT =
            """
            {"name":"Car payment","expectedAmount":"342.00",
             "schedule":{"kind":"MONTHLY","dayOfMonth":5}%s}
            """;

    @Test
    void creating_the_debt_from_the_bill_takes_its_name_and_its_amount_as_the_minimum() {
        Household household = seedHousehold();

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                CAR_PAYMENT.formatted(
                                        """
                                        ,"paysOffDebt":{"create":{"type":"CAR_LOAN",
                                         "balance":"18400.00","balanceDate":"%s","apr":"6.4"}}
                                        """
                                                .formatted(today())));

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("debtName")).isEqualTo("Car payment");
        String debtId = created.stringField("debtId");
        ApiResponse debt = household.owner().get("/api/debts/" + debtId);
        assertThat(debt.stringField("minimumPayment")).isEqualTo("342.0000");
        assertThat(debt.stringField("billId")).isEqualTo(created.stringField("id"));
        assertThat(debt.stringField("type")).isEqualTo("CAR_LOAN");
        assertThat(debt.stringField("currency")).isEqualTo("GBP");
    }

    @Test
    void a_refused_debt_leaves_no_bill_behind() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                CAR_PAYMENT.formatted(
                                        """
                                        ,"paysOffDebt":{"create":{"type":"CAR_LOAN",
                                         "balance":"0.00","balanceDate":"%s","apr":"6.4"}}
                                        """
                                                .formatted(today())));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Integer.class)).isZero();
    }

    @Test
    void an_existing_debt_is_linked_and_one_already_paid_by_another_bill_is_refused() {
        Household household = seedHousehold();
        UUID loan = createDebt(household.owner(), "Car loan", "18400.00", "6.400", "342.00", null);

        ApiResponse linked =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                CAR_PAYMENT.formatted(
                                        ",\"paysOffDebt\":{\"debtId\":\"" + loan + "\"}"));
        assertThat(linked.status()).isEqualTo(201);
        assertThat(linked.stringField("debtId")).isEqualTo(loan.toString());

        ApiResponse again =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Second","expectedAmount":"342.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":6},
                                 "paysOffDebt":{"debtId":"%s"}}
                                """
                                        .formatted(loan));
        assertThat(again.status()).isEqualTo(409);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bills WHERE name = 'Second'", Integer.class))
                .isZero();
    }

    @Test
    void an_edit_can_link_a_debt_too() {
        Household household = seedHousehold();
        UUID loan = createDebt(household.owner(), "Car loan", "18400.00", "6.400", "342.00", null);
        ApiResponse bill = household.owner().post("/api/bills", CAR_PAYMENT.formatted(""));

        ApiResponse patched =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + bill.stringField("id"),
                                "{\"version\":0,\"paysOffDebt\":{\"debtId\":\"%s\"}}"
                                        .formatted(loan));

        assertThat(patched.status()).isEqualTo(200);
        assertThat(patched.stringField("debtName")).isEqualTo("Car loan");
    }

    @Test
    void linking_and_creating_at_once_or_neither_is_refused() {
        Household household = seedHousehold();
        UUID loan = createDebt(household.owner(), "Car loan", "18400.00", "6.400", "342.00", null);

        ApiResponse both =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                CAR_PAYMENT.formatted(
                                        """
                                        ,"paysOffDebt":{"debtId":"%s","create":{"type":"CAR_LOAN",
                                         "balance":"18400.00","balanceDate":"%s","apr":"6.4"}}
                                        """
                                                .formatted(loan, today())));
        ApiResponse neither =
                household.owner().post("/api/bills", CAR_PAYMENT.formatted(",\"paysOffDebt\":{}"));

        assertThat(both.status()).isEqualTo(400);
        assertThat(neither.status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Integer.class)).isZero();
    }

    @Test
    void a_viewer_can_do_neither() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .viewer()
                        .post(
                                "/api/bills",
                                CAR_PAYMENT.formatted(
                                        """
                                        ,"paysOffDebt":{"create":{"type":"CAR_LOAN",
                                         "balance":"18400.00","balanceDate":"%s","apr":"6.4"}}
                                        """
                                                .formatted(today())));

        assertThat(refused.status()).isEqualTo(403);
    }
}
