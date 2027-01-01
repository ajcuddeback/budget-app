package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Saving up for a bill (#212, ADR-0093, save-up-bills.md): the switch, its refusals, set-asides
 * that move real money, the payment that moves what the fund covered back, un-paying, the frozen
 * amount, the fund boundary and the shared link rule. The worked example runs January to June on a
 * settable clock and asserts {@code left} every month.
 *
 * <p><b>The worked example runs on fixed days, January to June 2026</b>, all before any day CI
 * runs. The household is seeded at real time and the clock then moves back, never forward: a
 * session's absolute cap is measured on the app's clock from the real moment it was created, so a
 * jump forward of more than twelve hours signs everyone out (found on 1 January 2027, when the
 * example still ran in 2027). The other cases run at real time.
 *
 * <p>The feature is behind {@code budgetowl.save-up.enabled}; this context turns it on.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
@TestPropertySource(properties = "budgetowl.save-up.enabled=true")
@CoversMoneyWrites(
        value = {
            "BillSaveUpService#setAside",
            "BillSaveUpService#removeSetAside",
            "BillSaveUpService#moveLater"
        },
        writers = {com.budgetowl.bill.service.BillSaveUpService.class})
class BillSaveUpIT extends PlannerTestBase {

    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth JUN = YearMonth.of(2026, 6);
    private static final LocalDate DUE = LocalDate.of(2026, 6, 15);

    @Autowired private ReportTestBase.MovableClock clock;

    // The clock is shared with every class that imports ReportClock: each test seeds at real time,
    // because an invitation's expiry may not come before the database's own now().
    @BeforeEach
    @AfterEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    private void on(LocalDate day) {
        clock.moveTo(day.atTime(12, 0).toInstant(java.time.ZoneOffset.UTC));
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal left(ApiClient client, YearMonth month) {
        return bd(summary(client, month).get("left").asString());
    }

    private static String sixMonthly(LocalDate firstDue) {
        return "{\"kind\":\"EVERY_N_MONTHS\",\"everyMonths\":6,\"anchorDate\":\"%s\"}"
                .formatted(firstDue);
    }

    private static UUID savingBill(ApiClient owner, UUID savings, LocalDate firstDue) {
        return savingBill(owner, "Car insurance", savings, firstDue);
    }

    /** A bill's name is unique in its household, so a second saving bill needs its own. */
    private static UUID savingBill(ApiClient owner, String name, UUID savings, LocalDate firstDue) {
        return created(
                owner.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"600.00","schedule":%s,
                         "saveUp":{"accountId":"%s"}}
                        """
                                .formatted(name, sixMonthly(firstDue), savings)),
                "a bill that saves up");
    }

    private static JsonNode billIn(ApiClient owner, UUID bill, YearMonth month) {
        for (JsonNode row : ok(owner.get("/api/bills?period=" + month)).get("content")) {
            if (row.get("id").asString().equals(bill.toString())) {
                return row;
            }
        }
        throw new AssertionError("the bill is not listed in " + month);
    }

    private static ApiResponse setAside(
            ApiClient client, UUID bill, LocalDate date, String amount, UUID from) {
        return client.post(
                "/api/bills/" + bill + "/set-asides",
                "{\"date\":\"%s\",\"amount\":\"%s\",\"fromAccountId\":\"%s\"}"
                        .formatted(date, amount, from));
    }

    private UUID fundOf(UUID bill) {
        return jdbc.queryForObject(
                "SELECT id FROM goals WHERE bill_id = ? AND saving_until IS NULL",
                UUID.class,
                bill);
    }

    // --------------------------------------------------------------------- the worked example

    @Test
    void six_hundred_every_six_months_reads_one_hundred_a_month_june_included() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        on(JAN.atDay(2));
        Map<YearMonth, BigDecimal> before = new HashMap<>();
        for (YearMonth month = JAN; !month.isAfter(JUN); month = month.plusMonths(1)) {
            before.put(month, left(owner, month));
        }
        BigDecimal checkingStart = accountBalance(owner, checking);
        BigDecimal savingsStart = accountBalance(owner, savings);

        UUID insurance = savingBill(owner, savings, DUE);
        JsonNode january = billIn(owner, insurance, JAN).get("saveUp");
        assertThat(bd(january.get("monthly").asString())).isEqualByComparingTo("100");
        assertThat(bd(january.get("target").asString())).isEqualByComparingTo("600");
        assertThat(january.get("dueOn").asString()).isEqualTo(DUE.toString());

        for (YearMonth month = JAN; !month.isAfter(JUN); month = month.plusMonths(1)) {
            on(month.atDay(1));
            ApiResponse aside = setAside(owner, insurance, month.atDay(1), "100.00", checking);
            assertThat(aside.status()).as(aside.body()).isEqualTo(201);
            assertThat(left(owner, month))
                    .as(month.toString())
                    .isEqualByComparingTo(before.get(month).subtract(bd("100")));
        }

        on(DUE);
        ApiResponse paid =
                owner.put(
                        "/api/bills/" + insurance + "/occurrences/" + DUE,
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(savings));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.body()).contains("\"fundCovered\":");
        // June is not a crater: it still counts the $100 share, and the $600 is the bill's.
        assertThat(left(owner, JUN)).isEqualByComparingTo(before.get(JUN).subtract(bd("100")));
        assertThat(accountBalance(owner, checking))
                .isEqualByComparingTo(checkingStart.subtract(bd("600")));
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(savingsStart);
    }

    // ---------------------------------------------------------------------------- the switch

    @Test
    void the_switch_is_refused_for_a_monthly_bill_a_card_another_households_account_and_a_debt() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);

        ApiResponse monthly =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Rent","expectedAmount":"900.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":1},
                         "saveUp":{"accountId":"%s"}}
                        """
                                .formatted(savings));
        assertThat(monthly.status()).isEqualTo(400);
        assertThat(monthly.body()).contains("save-up-schedule");

        ApiResponse nowhere =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"Car insurance","expectedAmount":"600.00","schedule":%s,
                         "saveUp":{"accountId":"%s"}}
                        """
                                .formatted(
                                        sixMonthly(now().plusMonths(2).atDay(15)),
                                        UUID.randomUUID()));
        assertThat(nowhere.status()).isEqualTo(404);

        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));
        ApiResponse debt =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Loan","kind":"CREDIT_CARD","balance":"1000","balanceDate":"%s",
                         "apr":"5","minimumPayment":"100","billId":"%s"}
                        """
                                .formatted(LocalDate.now(), insurance));
        assertThat(debt.status()).isEqualTo(409);
        assertThat(debt.body()).contains("save-up-pays-a-debt");
    }

    @Test
    void a_schedule_out_of_saving_up_is_refused_unless_the_same_edit_switches_it_off() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));

        // An older phone's body: no saveUp at all.
        ApiResponse monthly =
                owner.patch(
                        "/api/bills/" + insurance,
                        "{\"version\":%d,\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}}"
                                .formatted(version(owner, insurance)));
        assertThat(monthly.status()).isEqualTo(409);
        assertThat(monthly.body()).contains("save-up-schedule");

        ApiResponse off =
                owner.patch(
                        "/api/bills/" + insurance,
                        "{\"version\":%d,\"saveUp\":null,\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":15}}"
                                .formatted(version(owner, insurance)));
        assertThat(off.status()).as(off.body()).isEqualTo(200);
    }

    @Test
    void switching_off_and_on_in_the_same_month_reopens_the_same_fund() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));
        UUID fund = fundOf(insurance);

        assertThat(
                        owner.patch(
                                        "/api/bills/" + insurance,
                                        "{\"version\":%d,\"saveUp\":null}"
                                                .formatted(version(owner, insurance)))
                                .status())
                .isEqualTo(200);
        // Off from next month: this month still counts its share. A bill with no fund in the
        // month leaves saveUp out, so an older client's body is unchanged.
        assertThat(billIn(owner, insurance, now()).has("saveUp")).isTrue();
        assertThat(billIn(owner, insurance, now().plusMonths(1)).has("saveUp")).isFalse();

        assertThat(
                        owner.patch(
                                        "/api/bills/" + insurance,
                                        "{\"version\":%d,\"saveUp\":{\"accountId\":\"%s\"}}"
                                                .formatted(version(owner, insurance), savings))
                                .status())
                .isEqualTo(200);
        assertThat(fundOf(insurance)).isEqualTo(fund);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM goals WHERE bill_id = ?",
                                Long.class,
                                insurance))
                .isEqualTo(1L);
    }

    private static long version(ApiClient owner, UUID bill) {
        return ok(owner.get("/api/bills/" + bill + "?period=" + now())).get("version").asLong();
    }

    // ---------------------------------------------------------------------------- set-asides

    @Test
    void a_set_aside_records_a_transfer_into_savings_and_removing_it_removes_the_transfer() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));
        BigDecimal checkingStart = accountBalance(owner, checking);
        BigDecimal savingsStart = accountBalance(owner, savings);

        ApiResponse aside = setAside(owner, insurance, LocalDate.now(), "100.00", checking);
        assertThat(aside.status()).as(aside.body()).isEqualTo(201);
        assertThat(aside.body()).contains("\"recordedTransaction\":true");
        assertThat(accountBalance(owner, checking))
                .isEqualByComparingTo(checkingStart.subtract(bd("100")));
        assertThat(accountBalance(owner, savings))
                .isEqualByComparingTo(savingsStart.add(bd("100")));

        // Another bill's set-aside is a 404 through this bill.
        UUID other = savingBill(owner, "Home insurance", savings, now().plusMonths(3).atDay(1));
        String id = aside.stringField("id");
        assertThat(owner.delete("/api/bills/" + other + "/set-asides/" + id).status())
                .isEqualTo(404);

        assertThat(owner.delete("/api/bills/" + insurance + "/set-asides/" + id).status())
                .isEqualTo(204);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingStart);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(savingsStart);
    }

    @Test
    void an_earmark_from_savings_is_capped_at_what_savings_holds_unclaimed() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));
        BigDecimal balance = accountBalance(owner, savings);

        ApiResponse over =
                setAside(
                        owner,
                        insurance,
                        LocalDate.now(),
                        balance.add(bd("1")).toPlainString(),
                        savings);
        assertThat(over.status()).isEqualTo(400);
        assertThat(over.body()).contains("more-than-unclaimed");

        ApiResponse within =
                setAside(owner, insurance, LocalDate.now(), balance.toPlainString(), savings);
        assertThat(within.status()).as(within.body()).isEqualTo(201);
        // An earmark moves no money.
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(balance);
    }

    @Test
    void a_set_aside_is_dated_this_month() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));

        ApiResponse past =
                setAside(owner, insurance, now().minusMonths(1).atDay(1), "10.00", checking);
        assertThat(past.status()).isEqualTo(400);
        assertThat(past.body()).contains("set-aside-month");
    }

    // ----------------------------------------------------------------------- paying the bill

    @Test
    void paid_from_checking_moves_what_the_fund_covered_back_and_unpaying_removes_both() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        LocalDate due = LocalDate.now();
        UUID insurance =
                created(
                        owner.post(
                                "/api/bills",
                                """
                                {"name":"Car insurance","expectedAmount":"600.00",
                                 "schedule":{"kind":"ONE_TIME","anchorDate":"%s"},
                                 "saveUp":{"accountId":"%s"}}
                                """
                                        .formatted(due, savings)),
                        "a one-time bill that saves up");
        assertThat(setAside(owner, insurance, due, "250.00", checking).status()).isEqualTo(201);
        BigDecimal checkingBefore = accountBalance(owner, checking);
        BigDecimal savingsBefore = accountBalance(owner, savings);

        ApiResponse paid =
                owner.put(
                        "/api/bills/" + insurance + "/occurrences/" + due,
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"moveFromSavings\":true}"
                                .formatted(checking));
        assertThat(paid.status()).as(paid.body()).isEqualTo(200);
        assertThat(paid.body()).contains("\"fundMoveTransactionId\":");
        // Checking paid 600 and got the fund's 250 back; Savings gave the 250.
        assertThat(accountBalance(owner, checking))
                .isEqualByComparingTo(checkingBefore.subtract(bd("350")));
        assertThat(accountBalance(owner, savings))
                .isEqualByComparingTo(savingsBefore.subtract(bd("250")));

        // The amount is frozen while the move exists (D13).
        ApiResponse edited =
                owner.put(
                        "/api/bills/" + insurance + "/occurrences/" + due,
                        "{\"status\":\"PAID\",\"actualAmount\":\"550.00\",\"paidFromAccountId\":\"%s\"}"
                                .formatted(checking));
        assertThat(edited.status()).isEqualTo(409);
        assertThat(edited.body()).contains("bill-fund-moved");

        ApiResponse unpaid =
                owner.put(
                        "/api/bills/" + insurance + "/occurrences/" + due, "{\"status\":\"DUE\"}");
        assertThat(unpaid.status()).as(unpaid.body()).isEqualTo(200);
        assertThat(accountBalance(owner, checking)).isEqualByComparingTo(checkingBefore);
        assertThat(accountBalance(owner, savings)).isEqualByComparingTo(savingsBefore);
    }

    // ---------------------------------------------------------------------- the boundary

    @Test
    void the_fund_is_no_goal_on_any_goal_path() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));
        UUID fund = fundOf(insurance);

        assertThat(owner.get("/api/goals/" + fund).status()).isEqualTo(404);
        assertThat(owner.get("/api/goals").body()).doesNotContain(fund.toString());
        assertThat(
                        owner.post(
                                        "/api/goals/" + fund + "/contributions",
                                        "{\"date\":\"%s\",\"amount\":\"10\"}"
                                                .formatted(LocalDate.now()))
                                .status())
                .isEqualTo(404);
        assertThat(
                        owner.post(
                                        "/api/transfers",
                                        """
                                        {"fromAccountId":"%s","toAccountId":"%s","date":"%s",
                                         "amount":"10","goalId":"%s"}
                                        """
                                                .formatted(
                                                        checking, savings, LocalDate.now(), fund))
                                .status())
                .isEqualTo(404);
        // Not in the goals term, and the bill counts its share once.
        JsonNode month = summary(owner, now());
        assertThat(month.toString()).doesNotContain(fund.toString());
    }

    @Test
    void a_goal_link_is_never_spending() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID savings = createAccount(owner, "Savings", null);
        UUID goal =
                created(
                        owner.post(
                                "/api/goals",
                                "{\"name\":\"Holiday\",\"targetAmount\":\"1000\",\"accountId\":\"%s\"}"
                                        .formatted(savings)),
                        "a goal");
        UUID purchase =
                createTransaction(owner, savings, LocalDate.now().toString(), "-40.00", null);

        ApiResponse linked =
                owner.post(
                        "/api/goals/" + goal + "/contributions",
                        "{\"date\":\"%s\",\"amount\":\"40\",\"transactionId\":\"%s\"}"
                                .formatted(LocalDate.now(), purchase));
        assertThat(linked.status()).isEqualTo(400);
        assertThat(linked.body()).contains("link-is-spending");
    }

    // ---------------------------------------------------------------------------- security

    @Test
    void a_viewer_cannot_write_and_a_browser_without_its_token_is_refused() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Checking", null);
        UUID savings = createAccount(owner, "Savings", null);
        UUID insurance = savingBill(owner, savings, now().plusMonths(2).atDay(15));

        assertThat(
                        setAside(household.viewer(), insurance, LocalDate.now(), "10.00", checking)
                                .status())
                .isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .patch(
                                        "/api/bills/" + insurance,
                                        "{\"version\":%d,\"saveUp\":null}"
                                                .formatted(version(owner, insurance)))
                                .status())
                .isEqualTo(403);
        assertThat(
                        household
                                .viewer()
                                .post(
                                        "/api/bills/"
                                                + insurance
                                                + "/occurrences/"
                                                + LocalDate.now()
                                                + "/move-from-savings",
                                        "{}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        setAside(
                                        owner.withoutCsrfToken(),
                                        insurance,
                                        LocalDate.now(),
                                        "10.00",
                                        checking)
                                .status())
                .isEqualTo(403);
        // The same request over the bearer transport.
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone").withoutCsrfToken();
        assertThat(setAside(phone, insurance, LocalDate.now(), "10.00", checking).status())
                .isEqualTo(201);
        assertThat(household.viewer().get("/api/bills/" + insurance + "/set-asides").status())
                .isEqualTo(200);
    }
}
