package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Reports spread a bill that saves up by what was set aside (#212, ADR-0093, D11): a set-aside is
 * the bill's spending in its month under the bill's category, the payment counts only what the fund
 * did not cover, switching off returns what the fund held as a negative line in its last month, the
 * CSV says which months include saving, and balances and net worth stay real. Both identity checks
 * run on every report read, so a wrong spread is a 500 here, not a figure.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
class SaveUpReportsIT extends PlannerTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    private record Setup(ApiClient owner, UUID checking, UUID savings, UUID bill) {}

    private Setup saving() {
        ApiClient owner = seedHousehold().owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = createCategory(owner, "Insurance", "EXPENSE", null);
        UUID bill =
                created(
                        owner.post(
                                "/api/bills",
                                """
                                {"name":"Car insurance","expectedAmount":"600.00",
                                 "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                 "categoryId":"%s","saveUp":{"accountId":"%s"}}
                                """
                                        .formatted(today(), insurance, savings)),
                        "a bill that saves up");
        return new Setup(owner, checking, savings, bill);
    }

    private static JsonNode thisMonth(ApiClient owner) {
        JsonNode report =
                ok(
                        owner.get(
                                "/api/reports/income-and-spending?from="
                                        + month()
                                        + "&to="
                                        + month()));
        return report.get("currencies").get(0).get("months").get(0);
    }

    private static BigDecimal insuranceSpending(ApiClient owner) {
        JsonNode report =
                ok(
                        owner.get(
                                "/api/reports/spending-by-category?from="
                                        + month()
                                        + "&to="
                                        + month()));
        for (JsonNode category : report.get("currencies").get(0).get("categories")) {
            if ("Insurance".equals(category.get("name").asString())) {
                return new BigDecimal(category.get("spending").asString());
            }
        }
        return BigDecimal.ZERO;
    }

    @Test
    void a_set_aside_is_the_bills_spending_in_its_month_and_the_payment_only_the_rest() {
        Setup s = saving();
        created(
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"amount\":\"100.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), s.checking())),
                "a set-aside");
        JsonNode saved = thisMonth(s.owner());
        assertThat(new BigDecimal(saved.get("spending").asString())).isEqualByComparingTo("100");
        assertThat(saved.get("savingFor").get(0).asString()).isEqualTo("Car insurance");
        assertThat(insuranceSpending(s.owner())).isEqualByComparingTo("100");
        BigDecimal savings = accountBalance(s.owner(), s.savings());

        ok(
                s.owner()
                        .put(
                                "/api/bills/" + s.bill() + "/occurrences/" + today(),
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(s.savings())));
        // 600 paid, 100 of it from the fund: the month shows 100 set aside + 500 not covered.
        JsonNode paid = thisMonth(s.owner());
        assertThat(new BigDecimal(paid.get("spending").asString())).isEqualByComparingTo("600");
        assertThat(insuranceSpending(s.owner())).isEqualByComparingTo("600");
        // Balances are the ledger's: the payment is real, all 600 of it.
        assertThat(accountBalance(s.owner(), s.savings()))
                .isEqualByComparingTo(savings.subtract(new BigDecimal("600")));
    }

    private static BigDecimal spendingOn(ApiClient owner, String name) {
        JsonNode report =
                ok(
                        owner.get(
                                "/api/reports/spending-by-category?from="
                                        + month()
                                        + "&to="
                                        + month()));
        for (JsonNode category : report.get("currencies").get(0).get("categories")) {
            if (name.equals(category.get("name").asString())) {
                return new BigDecimal(category.get("spending").asString());
            }
        }
        return BigDecimal.ZERO;
    }

    @Test
    void a_covered_payment_on_a_split_row_comes_off_each_line_in_proportion() {
        Setup s = saving();
        UUID other = createCategory(s.owner(), "Car costs", "EXPENSE", null);
        UUID insurance =
                jdbc.queryForObject(
                        "SELECT category_id FROM bills WHERE id = ?", UUID.class, s.bill());
        created(
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"amount\":\"120.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), s.checking())),
                "a set-aside");
        JsonNode paid =
                ok(
                        s.owner()
                                .put(
                                        "/api/bills/" + s.bill() + "/occurrences/" + today(),
                                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}"
                                                .formatted(s.savings())));
        String row = paid.get("transactionId").asString();
        long version = s.owner().get("/api/transactions/" + row).numberField("version");
        ApiResponse split =
                s.owner()
                        .patch(
                                "/api/transactions/" + row,
                                """
                                {"version":%d,"splits":[{"amount":"-400.00","categoryId":"%s"},
                                                        {"amount":"-200.00","categoryId":"%s"}]}
                                """
                                        .formatted(version, insurance, other));
        assertThat(split.status()).as(split.body()).isEqualTo(200);

        // 120 covered: 80 off the 400 line and 40 off the 200 line; the 120 set aside counts
        // under the bill's own category. The month still spends 600 in all.
        assertThat(spendingOn(s.owner(), "Insurance")).isEqualByComparingTo("440");
        assertThat(spendingOn(s.owner(), "Car costs")).isEqualByComparingTo("160");
        assertThat(new BigDecimal(thisMonth(s.owner()).get("spending").asString()))
                .isEqualByComparingTo("600");
    }

    @Test
    void switching_off_returns_what_the_fund_held_in_its_last_month() {
        Setup s = saving();
        created(
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"amount\":\"100.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), s.checking())),
                "a set-aside");
        long version =
                ok(s.owner().get("/api/bills/" + s.bill() + "?period=" + month()))
                        .get("version")
                        .asLong();
        ok(
                s.owner()
                        .patch(
                                "/api/bills/" + s.bill(),
                                "{\"version\":%d,\"saveUp\":null}".formatted(version)));

        JsonNode off = thisMonth(s.owner());
        assertThat(new BigDecimal(off.get("spending").asString())).isEqualByComparingTo("0");
        assertThat(insuranceSpending(s.owner())).isEqualByComparingTo("0");
    }

    @Test
    void the_csv_says_which_months_include_saving_and_a_plain_report_is_unchanged() {
        Setup s = saving();
        String csvPath = "/api/reports/income-and-spending?from=" + month() + "&to=" + month();
        ApiResponse before = s.owner().getAccepting(csvPath, "text/csv");
        assertThat(before.body()).doesNotContain("note");

        created(
                s.owner()
                        .post(
                                "/api/bills/" + s.bill() + "/set-asides",
                                "{\"date\":\"%s\",\"amount\":\"100.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), s.checking())),
                "a set-aside");
        ApiResponse after = s.owner().getAccepting(csvPath, "text/csv");
        assertThat(after.status()).isEqualTo(200);
        assertThat(after.body()).contains("note").contains("includes saving for Car insurance");
    }
}
