package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A debt paid through its bill (docs/features/debt-plan.md, What a debt pays each month; ADR-0047):
 * the split is asked before a difference counts, the cadence is followed, and a debt can carry its
 * own extra.
 *
 * <p>The owner's mortgage is the shape throughout: $218,454.93 at 5.625%, a $1,346.68 minimum and a
 * $2,100.00 bill that carries $600.00 of escrow.
 */
class DebtBillCadenceIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    @Test
    void nothing_above_the_minimum_counts_until_the_split_is_confirmed_then_the_extra_is_153_32() {
        Household household = seedHousehold();
        UUID bill = monthlyBill(household, "2100.00");
        UUID mortgage = mortgage(household, "Mortgage", bill, "");
        UUID twin = mortgage(household, "Twin", null, "");

        ApiResponse asked = household.owner().get("/api/debts/" + mortgage);
        assertThat(asked.body()).contains("\"billSplitConfirmed\":false");
        assertThat(asked.body()).contains("\"needsConfirming\":true");
        assertThat(asked.stringField("unexplained")).isEqualTo("753.3200");
        assertThat(asked.stringField("towardTheLoan")).isEqualTo("1346.6800");
        // No "Gone by" moves because the bill is above the minimum.
        String twinGoneBy = household.owner().get("/api/debts/" + twin).stringField("payoffMonth");
        assertThat(asked.stringField("payoffMonth")).isEqualTo(twinGoneBy);

        ApiResponse answered = patch(household, mortgage, "\"escrowPerPayment\":\"600.00\"");

        assertThat(answered.status()).isEqualTo(200);
        assertThat(answered.body())
                .contains("\"billSplitConfirmed\":true")
                .contains("\"needsConfirming\":false");
        assertThat(answered.stringField("towardTheLoan")).isEqualTo("1500.0000");
        assertThat(answered.stringField("extraPerPayment")).isEqualTo("153.3200");
        assertThat(YearMonth.parse(answered.stringField("payoffMonth")))
                .isBefore(YearMonth.parse(twinGoneBy));

        // The same as paying the minimum and $153.32 of one's own every month.
        ApiResponse ownExtra = patch(household, twin, "\"extraPerMonth\":\"153.32\"");
        assertThat(ownExtra.stringField("payoffMonth"))
                .isEqualTo(answered.stringField("payoffMonth"));
        assertThat(ownExtra.stringField("totalInterestLeft"))
                .isEqualTo(answered.stringField("totalInterestLeft"));
    }

    @Test
    void saying_the_split_is_confirmed_with_no_parts_counts_the_whole_difference_as_extra() {
        Household household = seedHousehold();
        UUID bill = monthlyBill(household, "2100.00");
        UUID mortgage = mortgage(household, "Mortgage", bill, "");

        ApiResponse answered = patch(household, mortgage, "\"billSplitConfirmed\":true");

        assertThat(answered.stringField("towardTheLoan")).isEqualTo("2100.0000");
        assertThat(answered.stringField("extraPerPayment")).isEqualTo("753.3200");
    }

    @Test
    void a_new_debt_saved_with_its_split_is_confirmed_and_linking_another_bill_asks_again() {
        Household household = seedHousehold();
        UUID bill = monthlyBill(household, "2100.00");
        UUID other = monthlyBill(household, "2200.00");
        UUID mortgage = mortgage(household, "Mortgage", bill, "\"escrowPerPayment\":\"600.00\",");

        assertThat(household.owner().get("/api/debts/" + mortgage).body())
                .contains("\"billSplitConfirmed\":true");

        ApiResponse relinked = patch(household, mortgage, "\"billId\":\"" + other + "\"");
        assertThat(relinked.body())
                .contains("\"billSplitConfirmed\":false")
                .contains("\"needsConfirming\":true");
    }

    @Test
    void parts_above_the_bill_are_stored_and_said_not_refused() {
        Household household = seedHousehold();
        UUID bill = monthlyBill(household, "500.00");
        UUID loan = mortgage(household, "Odd", bill, "");

        ApiResponse stored = patch(household, loan, "\"escrowPerPayment\":\"900.00\"");

        assertThat(stored.status()).isEqualTo(200);
        assertThat(stored.body()).contains("\"partsExceedBill\":true");
        assertThat(stored.stringField("towardTheLoan")).isEqualTo("0.0000");
    }

    @Test
    void a_fortnightly_bill_pays_on_its_dates_and_the_chart_reaches_zero_after_gone_by()
            throws Exception {
        Household household = seedHousehold();
        UUID bill =
                createBill(
                        household,
                        "325.00",
                        "{\"kind\":\"FORTNIGHTLY\",\"dayOfWeek\":\"FRIDAY\","
                                + "\"anchorDate\":\"2026-11-27\"}");
        UUID car = loan(household, "Car", "18000.00", "6.400", "650.00", bill);
        UUID monthly = loan(household, "Monthly", "18000.00", "6.400", "650.00", null);
        patch(household, car, "\"billSplitConfirmed\":true");

        ApiResponse detail = household.owner().get("/api/debts/" + car);
        YearMonth goneBy = YearMonth.parse(detail.stringField("payoffMonth"));
        assertThat(goneBy)
                .as("26 payments of $325 clear it sooner than 12 of $650")
                .isBefore(
                        YearMonth.parse(
                                household
                                        .owner()
                                        .get("/api/debts/" + monthly)
                                        .stringField("payoffMonth")));

        JsonNode pace = JSON.readTree(detail.body()).get("pace");
        JsonNode last = pace.get(pace.size() - 1);
        JsonNode beforeLast = pace.get(pace.size() - 2);
        // A point is what is owed at the START of its month: the line reaches zero at the start
        // of the month after Gone by, which is Gone by's closing balance.
        assertThat(YearMonth.parse(last.get("month").asString())).isEqualTo(goneBy.plusMonths(1));
        assertThat(last.get("balance").asString()).isEqualTo("0.0000");
        assertThat(beforeLast.get("balance").asString()).isNotEqualTo("0.0000");
    }

    @Test
    void the_new_fields_are_validated_and_a_viewer_cannot_set_them() {
        Household household = seedHousehold();
        UUID loan = loan(household, "Loan", "5000.00", "5.000", "100.00", null);
        long version = household.owner().get("/api/debts/" + loan).numberField("version");

        ApiResponse negative =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + loan,
                                "{\"extraPerMonth\":\"-5.00\",\"version\":" + version + "}");
        ApiResponse number =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + loan,
                                "{\"escrowPerPayment\":600,\"version\":" + version + "}");
        ApiResponse viewer =
                household
                        .viewer()
                        .patch(
                                "/api/debts/" + loan,
                                "{\"extraPerMonth\":\"5.00\",\"version\":" + version + "}");

        assertThat(negative.status()).isEqualTo(400);
        assertThat(negative.body()).contains("extraPerMonth");
        assertThat(number.status()).isEqualTo(400);
        assertThat(viewer.status()).isEqualTo(403);
        assertThat(household.owner().get("/api/debts/" + loan).body())
                .contains("\"extraPerMonth\":null");
    }

    // ------------------------------------------------------------------------------- helpers

    private UUID monthlyBill(Household household, String amount) {
        // The last day of the month, so its next date is this month, as a debt with no bill's is.
        return createBill(household, amount, "{\"kind\":\"MONTHLY\",\"dayOfMonth\":31}");
    }

    private UUID createBill(Household household, String amount, String schedule) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                "{\"name\":\"Bill "
                                        + UUID.randomUUID()
                                        + "\",\"expectedAmount\":\""
                                        + amount
                                        + "\",\"schedule\":"
                                        + schedule
                                        + "}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID mortgage(Household household, String name, UUID bill, String extraFields) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"%s","kind":"INSTALLMENT","type":"MORTGAGE",%s
                                 "balance":"218454.93","balanceDate":"%s","apr":"5.625",
                                 "minimumPayment":"1346.68","billId":%s}
                                """
                                        .formatted(
                                                name,
                                                extraFields,
                                                today(),
                                                bill == null ? "null" : "\"" + bill + "\""));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID loan(
            Household household,
            String name,
            String balance,
            String apr,
            String minimum,
            UUID bill) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"%s","kind":"INSTALLMENT","balance":"%s",
                                 "balanceDate":"%s","apr":"%s","minimumPayment":"%s","billId":%s}
                                """
                                        .formatted(
                                                name,
                                                balance,
                                                today(),
                                                apr,
                                                minimum,
                                                bill == null ? "null" : "\"" + bill + "\""));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private static ApiResponse patch(Household household, UUID debt, String fields) {
        long version = household.owner().get("/api/debts/" + debt).numberField("version");
        ApiResponse patched =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                "{" + fields + ",\"version\":" + version + "}");
        assertThat(patched.status()).as(patched.body()).isEqualTo(200);
        return patched;
    }
}
