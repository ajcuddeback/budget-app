package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A debt paid through a bill that ends (#85, debt-plan.md, "When the bill ends"): up to the bill's
 * end date the debt is paid on the bill's dates, and from the first month the bill no longer falls
 * in, at its own minimum, exactly as if no bill were linked. The payoff month, each month's payment
 * either side of the end, and What's left agree on it.
 *
 * <p>A $12,000 loan at 6% with a $300 minimum, paid by a $400 bill on the last day of each month
 * whose split says all of it goes to the loan. The bill ends at the end of the month three months
 * from now.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtBillEndIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth now() {
        return YearMonth.from(today());
    }

    private static YearMonth lastBillMonth() {
        return now().plusMonths(3);
    }

    @Test
    void after_the_bill_ends_the_debt_pays_its_minimum_as_if_no_bill_were_linked() {
        Household household = seedHousehold();
        UUID bill = bill(household, lastBillMonth().atEndOfMonth().toString());
        UUID loan = loan(household, bill, null);
        patch(household, loan, "\"billSplitConfirmed\":true");

        Map<YearMonth, String> paid = paidByMonth(household, loan);
        assertThat(paid.get(lastBillMonth())).as("the bill's last month").isEqualTo("400.0000");
        assertThat(paid.get(lastBillMonth().minusMonths(1))).isEqualTo("400.0000");
        assertThat(paid.get(lastBillMonth().plusMonths(1)))
                .as("the first month without the bill")
                .isEqualTo("300.0000");
        assertThat(paid.get(lastBillMonth().plusMonths(2))).isEqualTo("300.0000");

        ApiResponse detail = household.owner().get("/api/debts/" + loan);
        String payoffMonth = detail.stringField("payoffMonth");
        String interest = detail.stringField("totalInterestLeft");
        String planPayoff = rungPayoff(household, loan);
        assertThat(planPayoff).as("the debt plan says the same").isEqualTo(payoffMonth);

        // What's left counts the same payment the plan makes, on both sides of the end.
        assertThat(debtPayments(household, lastBillMonth())).isEqualTo(paid.get(lastBillMonth()));
        assertThat(debtPayments(household, lastBillMonth().plusMonths(1)))
                .isEqualTo(paid.get(lastBillMonth().plusMonths(1)));

        // The same loan with no bill, paying $100 of its own on top until the same month: the
        // payoff and the interest are the bill's to the cent.
        assertThat(household.owner().delete("/api/debts/" + loan).status()).isEqualTo(204);
        UUID twin = loan(household, null, "\"extraPerMonth\":\"100.00\",");
        ApiResponse stopped =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + twin,
                                """
                                {"extraPerMonth":"0.00","effectiveMonth":"%s","version":%d}
                                """
                                        .formatted(
                                                lastBillMonth().plusMonths(1),
                                                household
                                                        .owner()
                                                        .get("/api/debts/" + twin)
                                                        .numberField("version")));
        assertThat(stopped.status()).as(stopped.body()).isEqualTo(200);
        ApiResponse twinDetail = household.owner().get("/api/debts/" + twin);
        assertThat(twinDetail.stringField("payoffMonth")).isEqualTo(payoffMonth);
        assertThat(twinDetail.stringField("totalInterestLeft")).isEqualTo(interest);
        assertThat(paidByMonth(household, twin)).isEqualTo(paid);
    }

    @Test
    void before_the_end_date_nothing_changes() {
        Household household = seedHousehold();
        UUID bill = bill(household, null);
        UUID loan = loan(household, bill, null);
        patch(household, loan, "\"billSplitConfirmed\":true");
        Map<YearMonth, String> goingOn = paidByMonth(household, loan);
        String goingOnPayoff =
                household.owner().get("/api/debts/" + loan).stringField("payoffMonth");

        // An end date far after the payoff touches nothing the projection computes.
        long version =
                household
                        .owner()
                        .get("/api/bills/" + bill + "?period=" + now())
                        .numberField("version");
        ApiResponse ended =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + bill,
                                "{\"version\":%d,\"endDate\":\"2099-12-31\"}".formatted(version));
        assertThat(ended.status()).isEqualTo(200);

        assertThat(paidByMonth(household, loan)).isEqualTo(goingOn);
        assertThat(household.owner().get("/api/debts/" + loan).stringField("payoffMonth"))
                .isEqualTo(goingOnPayoff);
        assertThat(goingOn.values()).first().isEqualTo("400.0000");
    }

    // ------------------------------------------------------------------------------- helpers

    private UUID bill(Household household, String endDate) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Car payment","expectedAmount":"400.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":31}%s}
                                """
                                        .formatted(
                                                endDate == null
                                                        ? ""
                                                        : ",\"endDate\":\"" + endDate + "\""));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID loan(Household household, UUID bill, String extraFields) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car loan","kind":"INSTALLMENT","type":"CAR_LOAN",%s
                                 "balance":"12000.00","balanceDate":"%s","apr":"6.000",
                                 "minimumPayment":"300.00","billId":%s}
                                """
                                        .formatted(
                                                extraFields == null ? "" : extraFields,
                                                today(),
                                                bill == null ? "null" : "\"" + bill + "\""));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static void patch(Household household, UUID debt, String fields) {
        long version = household.owner().get("/api/debts/" + debt).numberField("version");
        ApiResponse patched =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                "{" + fields + ",\"version\":" + version + "}");
        assertThat(patched.status()).as(patched.body()).isEqualTo(200);
    }

    /** Each projected month's payment, from the debt page's schedule. */
    private static Map<YearMonth, String> paidByMonth(Household household, UUID debt) {
        ApiResponse schedule = household.owner().get("/api/debts/" + debt + "/schedule");
        assertThat(schedule.status()).as(schedule.body()).isEqualTo(200);
        Map<YearMonth, String> paid = new LinkedHashMap<>();
        for (JsonNode year : JSON.readTree(schedule.body()).get("years")) {
            for (JsonNode month : year.get("months")) {
                paid.put(
                        YearMonth.parse(month.get("month").asString()),
                        month.get("paid").asString());
            }
        }
        assertThat(paid).isNotEmpty();
        return paid;
    }

    private static String rungPayoff(Household household, UUID debt) {
        ApiResponse plan = household.owner().get("/api/debt-plan");
        assertThat(plan.status()).as(plan.body()).isEqualTo(200);
        JsonNode rungs =
                JSON.readTree(plan.body()).get("currencies").get(0).get("selected").get("rungs");
        for (JsonNode rung : rungs) {
            if (debt.toString().equals(rung.get("debtId").asString())) {
                return rung.get("payoffMonth").asString();
            }
        }
        throw new AssertionError("no rung for the debt in " + plan.body());
    }

    private static String debtPayments(Household household, YearMonth month) {
        ApiResponse summary = household.owner().get("/api/periods/" + month + "/summary");
        assertThat(summary.status()).as(summary.body()).isEqualTo(200);
        return summary.stringField("debtPayments");
    }
}
