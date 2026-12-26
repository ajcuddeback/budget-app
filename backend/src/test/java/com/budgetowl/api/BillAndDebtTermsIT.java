package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A bill's amount and a debt's terms change <b>from a date</b> (ADR-0056, docs/features/bills-and-
 * income.md, "Bill and debt terms change from a date"), end to end against a real PostgreSQL.
 *
 * <p>The household's clock is movable, as in {@code DebtPlanHistoryIT}, and shares its Spring
 * context: it is seeded at real time and then lives on {@link #DEMO_TODAY}, in the real past, so
 * "next January" is always in the future of the household's calendar and the test never depends on
 * the day it runs.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
@CoversMoneyWrites(
        value = {"DebtTermsHistoryService#remove", "DebtTermsHistoryService#replaceFrom"},
        writers = {com.budgetowl.debt.service.DebtTermsHistoryService.class})
class BillAndDebtTermsIT extends ApiTestBase {

    private static final Instant DEMO_TODAY = Instant.parse("2026-08-20T12:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private DemoFixtureIT.SettableClock clock;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private PlatformTransactionManager transactionManager;

    @BeforeEach
    void followRealTimeUntilTheHouseholdIsSeeded() {
        clock.moveTo(Instant.now());
    }

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Elsewhere'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute(
                "CREATE UNIQUE INDEX IF NOT EXISTS uq_households_singleton ON households ((true))");
    }

    // ----------------------------------------------------- the owner's mortgage, escrow in January

    /**
     * The owner's shape: $218,454.93 at 5.625%, a $1,346.68 minimum, a $2,100.00 bill that carries
     * $600.00 of escrow, beside a card and a car loan under one plan. The escrow rises to $650.00
     * from next January and nothing before it may move.
     */
    @Test
    void escrow_from_next_january_changes_nothing_before_it_and_exactly_the_delta_after() {
        Mortgage seed = seedTheMortgage();
        ApiClient owner = seed.household().owner();
        job.rebuildStale();
        Captured before = capture(seed);

        ApiResponse changed =
                owner.patch(
                        "/api/debts/" + seed.mortgage(),
                        """
                        {"escrowPerPayment":"650.00","effectiveMonth":"2027-01","version":%d}
                        """
                                .formatted(versionOf(owner, "/api/debts/" + seed.mortgage())));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);

        // The change is marked from the first day of the month it starts in, and not before.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT from_day FROM net_worth_dirty WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2027-01-01"));
        job.rebuildStale();
        Captured after = capture(seed);

        // Today's terms are this month's row: nothing about the page the household is looking at
        // moves, and it says what is scheduled.
        assertThat(changed.stringField("escrowPerPayment")).isEqualTo("600.0000");
        assertThat(changed.stringField("towardTheLoan")).isEqualTo("1500.0000");
        assertThat(changed.stringField("nextTermsChange")).isEqualTo("2027-01");

        // Every Bills & income summary before January is identical to the cent, and so is every
        // one after it: the bill carries the mortgage, and what the bill costs did not change.
        assertThat(after.summaries()).isEqualTo(before.summaries());
        // Net worth and the debt plan's history are what they were, every day.
        assertThat(after.netWorth()).isEqualTo(before.netWorth());
        assertThat(after.planHistory()).isEqualTo(before.planHistory());
        assertThat(JSON.readTree(before.planHistory()).get("points"))
                .as("the history it is compared with is not empty")
                .isNotEmpty();

        // The plan's ladder, month by month. Before January every row of every debt is the same.
        for (UUID debt : List.of(seed.mortgage(), seed.visa(), seed.car())) {
            Map<String, JsonNode> was = before.schedules().get(debt);
            Map<String, JsonNode> now = after.schedules().get(debt);
            assertThat(was).isNotEmpty();
            for (String month : was.keySet()) {
                if (YearMonth.parse(month).isBefore(YearMonth.of(2027, 1))) {
                    assertThat(now.get(month))
                            .as("%s in %s, before the change", debt, month)
                            .isEqualTo(was.get(month));
                }
            }
        }
        // From January the mortgage pays exactly the escrow difference less, every month, and the
        // others are paid what they were: the extra is the plan's, and it did not move.
        BigDecimal delta = new BigDecimal("-50.00");
        for (int month = 1; month <= 12; month++) {
            String key = YearMonth.of(2027, month).toString();
            assertThat(paid(after.schedules().get(seed.mortgage()), key))
                    .as("the mortgage's payment in %s", key)
                    .isEqualByComparingTo(
                            paid(before.schedules().get(seed.mortgage()), key).add(delta));
            if (before.schedules().get(seed.visa()).containsKey(key)) {
                assertThat(paid(after.schedules().get(seed.visa()), key))
                        .as("the card's payment in %s", key)
                        .isEqualByComparingTo(paid(before.schedules().get(seed.visa()), key));
            }
        }
        assertThat(before.schedules().get(seed.visa()).containsKey("2027-03"))
                .as("the card is still being paid in the months compared")
                .isTrue();
        assertThat(paid(before.schedules().get(seed.mortgage()), "2027-01"))
                .isEqualByComparingTo("1500.00");
        assertThat(paid(after.schedules().get(seed.mortgage()), "2027-01"))
                .isEqualByComparingTo("1450.00");

        // The history of the changes: the first row has always applied; the second starts in
        // January and is what changed.
        ApiResponse rows = owner.get("/api/debts/" + seed.mortgage() + "/terms");
        assertThat(rows.status()).isEqualTo(200);
        JsonNode list = JSON.readTree(rows.body());
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("effectiveMonth").isNull()).isTrue();
        assertThat(list.get(0).get("escrowPerPayment").asString()).isEqualTo("600.0000");
        assertThat(list.get(1).get("effectiveMonth").asString()).isEqualTo("2027-01");
        assertThat(list.get(1).get("escrowPerPayment").asString()).isEqualTo("650.0000");
        assertThat(list.get(1).get("minimumPayment").asString()).isEqualTo("1346.6800");
        // The debts columns are the mirror of the row in force today.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT escrow_per_payment FROM debts WHERE id = ?",
                                BigDecimal.class,
                                seed.mortgage()))
                .isEqualByComparingTo("600.00");

        // Removing the change puts the figures back, and marks the same day again.
        job.rebuildStale();
        UUID second = UUID.fromString(list.get(1).get("id").asString());
        assertThat(owner.delete("/api/debts/" + seed.mortgage() + "/terms/" + second).status())
                .isEqualTo(204);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT from_day FROM net_worth_dirty WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2027-01-01"));
        job.rebuildStale();
        Captured removed = capture(seed);
        assertThat(removed.schedules()).isEqualTo(before.schedules());
        assertThat(removed.summaries()).isEqualTo(before.summaries());
        assertThat(
                        JSON.readTree(owner.get("/api/debts/" + seed.mortgage()).body())
                                .get("debt")
                                .get("nextTermsChange")
                                .isNull())
                .isTrue();
    }

    @Test
    void a_rate_from_a_month_changes_the_estimated_interest_from_that_month_only() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID checking = createAccount(owner, "Everyday", "4417");
        jdbc.update("UPDATE accounts SET created_at = TIMESTAMPTZ '2026-01-01 09:00:00+00'");
        createTransaction(owner, checking, "2026-05-02", "-30.00", null);
        // Four months of no payment since the statement: May, June, July and August are each
        // charged one month's interest on the opening balance, and the minimum is assumed paid.
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-04-01", "12.000", "100.00");
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        job.rebuildStale();
        Map<LocalDate, BigDecimal> before = debtsByDay(householdId);
        assertThat(estimate(owner, loan)).isEqualByComparingTo(estimated("12", "12", "12", "12"));

        ApiResponse changed =
                owner.patch(
                        "/api/debts/" + loan,
                        """
                        {"apr":"24.000","effectiveMonth":"2026-07","version":%d}
                        """
                                .formatted(versionOf(owner, "/api/debts/" + loan)));
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT from_day FROM net_worth_dirty WHERE household_id = ?",
                                LocalDate.class,
                                householdId))
                .isEqualTo(LocalDate.parse("2026-07-01"));
        job.rebuildStale();

        // July and August are charged at 24%, May and June at what they were.
        assertThat(estimate(owner, loan)).isEqualByComparingTo(estimated("12", "12", "24", "24"));
        assertThat(estimate(owner, loan))
                .isNotEqualByComparingTo(estimated("12", "12", "12", "12"));
        Map<LocalDate, BigDecimal> after = debtsByDay(householdId);
        List<LocalDate> moved = new ArrayList<>();
        for (Map.Entry<LocalDate, BigDecimal> day : before.entrySet()) {
            if (day.getValue().compareTo(after.get(day.getKey())) != 0) {
                moved.add(day.getKey());
            }
        }
        assertThat(moved).isNotEmpty();
        assertThat(moved.getFirst())
                .as("the first day the history moves is the first day of the month it starts in")
                .isEqualTo(LocalDate.parse("2026-07-01"));
        assertThat(before.keySet()).isEqualTo(after.keySet());

        // Today's terms are this month's row, and the month a rate was released in changes with it.
        ApiResponse detail = owner.get("/api/debts/" + loan);
        assertThat(detail.stringField("apr")).isEqualTo("24.000");
        assertThat(JSON.readTree(detail.body()).get("debt").get("nextTermsChange").isNull())
                .isTrue();
    }

    @Test
    void a_future_rate_leaves_this_months_terms_and_shows_when_it_starts() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-08-01", "12.000", "100.00");

        ApiResponse scheduled =
                owner.patch(
                        "/api/debts/" + loan,
                        """
                        {"apr":"6.000","minimumPayment":"150.00","effectiveMonth":"2027-02",
                         "version":%d}
                        """
                                .formatted(versionOf(owner, "/api/debts/" + loan)));

        assertThat(scheduled.status()).as(scheduled.body()).isEqualTo(200);
        assertThat(scheduled.stringField("apr")).isEqualTo("12.000");
        assertThat(scheduled.stringField("minimumPayment")).isEqualTo("100.0000");
        assertThat(scheduled.stringField("nextTermsChange")).isEqualTo("2027-02");
        // Its version moved though the debt's own columns did not: a stale writer is refused.
        assertThat(
                        owner.patch("/api/debts/" + loan, "{\"name\":\"Renamed\",\"version\":0}")
                                .status())
                .isEqualTo(409);
        // The projection reads January at 12% and February on at 6%: the schedule's interest is
        // charged on the opening balance at each month's own rate.
        List<JsonNode> months = scheduleMonths(owner, loan);
        JsonNode january = month(months, "2027-01");
        JsonNode february = month(months, "2027-02");
        BigDecimal januaryOpening = new BigDecimal(january.get("openingBalance").asString());
        BigDecimal februaryOpening = new BigDecimal(february.get("openingBalance").asString());
        assertThat(new BigDecimal(january.get("interest").asString()))
                .isEqualByComparingTo(interest(januaryOpening, "12"));
        assertThat(new BigDecimal(february.get("interest").asString()))
                .isEqualByComparingTo(interest(februaryOpening, "6"));
        assertThat(new BigDecimal(february.get("paid").asString())).isEqualByComparingTo("150.00");
        assertThat(new BigDecimal(january.get("paid").asString())).isEqualByComparingTo("100.00");
    }

    // ------------------------------------------------------------------------------------ bills

    @Test
    void a_bill_amount_from_a_date_leaves_what_came_before_it_and_what_was_paid() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "40.00", 15);
        // August 15th was paid at $41.00 against the $40.00 expected.
        assertThat(
                        owner.put(
                                        "/api/bills/" + water + "/occurrences/2026-08-15",
                                        "{\"status\":\"PAID\",\"actualAmount\":\"41.00\","
                                                + "\"paidDate\":\"2026-08-15\"}")
                                .status())
                .isEqualTo(200);

        ApiResponse raised =
                patchBill(
                        owner,
                        water,
                        "\"expectedAmount\":\"55.00\",\"effectiveFrom\":\"2026-09-01\"");

        assertThat(raised.status()).as(raised.body()).isEqualTo(200);
        assertThat(raised.stringField("expectedAmount")).isEqualTo("40.0000");
        assertThat(raised.stringField("nextTermsChange")).isEqualTo("2026-09-01");
        assertThat(occurrenceAmount(owner, water, "2026-07", "2026-07-15")).isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-08", "2026-08-15")).isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("55.0000");
        assertThat(occurrenceAmount(owner, water, "2026-12", "2026-12-15")).isEqualTo("55.0000");

        // A change from August 1st replaces the one that started on September 1st, and August's
        // unpaid occurrences take it while the paid one keeps the $40.00 it stored.
        ApiResponse again =
                patchBill(
                        owner,
                        water,
                        "\"expectedAmount\":\"60.00\",\"effectiveFrom\":\"2026-08-01\"");

        assertThat(again.status()).as(again.body()).isEqualTo(200);
        assertThat(again.stringField("expectedAmount")).isEqualTo("60.0000");
        assertThat(JSON.readTree(again.body()).get("nextTermsChange").isNull()).isTrue();
        assertThat(occurrenceAmount(owner, water, "2026-07", "2026-07-15")).isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-08", "2026-08-15"))
                .as("a paid occurrence never moves")
                .isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("60.0000");
        JsonNode rows = JSON.readTree(owner.get("/api/bills/" + water + "/terms").body());
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("effectiveFrom").isNull()).isTrue();
        assertThat(rows.get(1).get("effectiveFrom").asString()).isEqualTo("2026-08-01");
        assertThat(rows.get(1).get("expectedAmount").asString()).isEqualTo("60.0000");
        assertThat(rows.get(1).get("currency").asString()).isEqualTo("GBP");

        // A tolerance moves with the amount, from the same date.
        ApiResponse varies =
                patchBill(
                        owner,
                        water,
                        "\"amountVaries\":true,\"tolerance\":\"8.00\","
                                + "\"effectiveFrom\":\"2026-10-01\"");
        assertThat(varies.status()).as(varies.body()).isEqualTo(200);
        JsonNode tail = JSON.readTree(owner.get("/api/bills/" + water + "/terms").body());
        assertThat(tail).hasSize(3);
        assertThat(tail.get(2).get("amountVaries").asBoolean()).isTrue();
        assertThat(tail.get(2).get("tolerance").asString()).isEqualTo("8.0000");
        assertThat(tail.get(2).get("expectedAmount").asString())
                .as("the amount carries over from the row in force")
                .isEqualTo("60.0000");
        assertThat(tail.get(1).get("amountVaries").asBoolean()).isFalse();
    }

    @Test
    void removing_a_row_falls_back_to_the_one_before_and_the_first_row_stays() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "40.00", 15);
        patchBill(owner, water, "\"expectedAmount\":\"50.00\",\"effectiveFrom\":\"2026-06-01\"");
        patchBill(owner, water, "\"expectedAmount\":\"70.00\",\"effectiveFrom\":\"2026-09-01\"");
        JsonNode rows = JSON.readTree(owner.get("/api/bills/" + water + "/terms").body());
        assertThat(rows).hasSize(3);
        UUID first = UUID.fromString(rows.get(0).get("id").asString());
        UUID middle = UUID.fromString(rows.get(1).get("id").asString());
        UUID last = UUID.fromString(rows.get(2).get("id").asString());
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("70.0000");

        // Any later row can be removed, the middle one included: the figures fall back to the row
        // before whatever is left.
        assertThat(owner.delete("/api/bills/" + water + "/terms/" + last).status()).isEqualTo(204);
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("50.0000");
        assertThat(owner.delete("/api/bills/" + water + "/terms/" + middle).status())
                .isEqualTo(204);
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-06", "2026-06-15")).isEqualTo("40.0000");
        assertThat(
                        owner.get("/api/bills/" + water + "?period=2026-08")
                                .stringField("expectedAmount"))
                .isEqualTo("40.0000");
        // The mirror an older release reads follows the row in force.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT expected_amount FROM bills WHERE id = ?",
                                BigDecimal.class,
                                water))
                .isEqualByComparingTo("40.00");

        // The first row has always applied: it is never removed, and it is not removed twice.
        ApiResponse refused = owner.delete("/api/bills/" + water + "/terms/" + first);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("terms-first-row-required");
        assertThat(owner.delete("/api/bills/" + water + "/terms/" + last).status()).isEqualTo(404);
    }

    @Test
    void an_older_client_that_names_no_date_changes_today_and_never_the_past() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "40.00", 15);
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-06-01", "12.000", "100.00");
        long debtVersion = versionOf(owner, "/api/debts/" + loan);

        ApiResponse billed = patchBill(owner, water, "\"expectedAmount\":\"45.00\"");
        ApiResponse debted =
                owner.patch(
                        "/api/debts/" + loan,
                        "{\"minimumPayment\":\"130.00\",\"version\":" + debtVersion + "}");

        assertThat(billed.status()).as(billed.body()).isEqualTo(200);
        assertThat(debted.status()).as(debted.body()).isEqualTo(200);
        // The bill from today (the 20th): the 15th has gone and keeps what it was, the next one
        // is the new amount.
        assertThat(occurrenceAmount(owner, water, "2026-08", "2026-08-15")).isEqualTo("40.0000");
        assertThat(occurrenceAmount(owner, water, "2026-09", "2026-09-15")).isEqualTo("45.0000");
        JsonNode billRows = JSON.readTree(owner.get("/api/bills/" + water + "/terms").body());
        assertThat(billRows.get(1).get("effectiveFrom").asString()).isEqualTo("2026-08-20");
        // The debt from this month: July's minimum is what it was and August's is the new one.
        assertThat(debted.stringField("minimumPayment")).isEqualTo("130.0000");
        JsonNode debtRows = JSON.readTree(owner.get("/api/debts/" + loan + "/terms").body());
        assertThat(debtRows.get(1).get("effectiveMonth").asString()).isEqualTo("2026-08");
        assertThat(debtMinimums(owner, "2026-07")).isEqualTo("100.0000");
        assertThat(debtMinimums(owner, "2026-08")).isEqualTo("130.0000");

        // Resending what is in force adds nothing, and drops nothing scheduled for later.
        patchBill(owner, water, "\"expectedAmount\":\"50.00\",\"effectiveFrom\":\"2027-01-01\"");
        ApiResponse same = patchBill(owner, water, "\"expectedAmount\":\"45.00\"");
        assertThat(same.status()).isEqualTo(200);
        assertThat(JSON.readTree(owner.get("/api/bills/" + water + "/terms").body())).hasSize(3);
        assertThat(same.stringField("nextTermsChange")).isEqualTo("2027-01-01");
        ApiResponse sameDebt =
                owner.patch(
                        "/api/debts/" + loan,
                        "{\"minimumPayment\":\"130.00\",\"version\":"
                                + versionOf(owner, "/api/debts/" + loan)
                                + "}");
        assertThat(sameDebt.status()).isEqualTo(200);
        assertThat(JSON.readTree(owner.get("/api/debts/" + loan + "/terms").body())).hasSize(2);
    }

    // ------------------------------------------------------------------------------- refusals

    @Test
    void a_date_without_a_change_and_a_date_outside_the_calendar_are_refused() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "40.00", 15);
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-06-01", "12.000", "100.00");

        ApiResponse idle = patchBill(owner, water, "\"effectiveFrom\":\"2026-09-01\"");
        ApiResponse ancient =
                patchBill(
                        owner,
                        water,
                        "\"expectedAmount\":\"41.00\",\"effectiveFrom\":\"1800-01-01\"");
        ApiResponse malformed =
                patchBill(owner, water, "\"expectedAmount\":\"41.00\",\"effectiveFrom\":\"soon\"");
        ApiResponse debtAncient =
                owner.patch(
                        "/api/debts/" + loan,
                        "{\"minimumPayment\":\"90.00\",\"effectiveMonth\":\"1800-01\",\"version\":"
                                + versionOf(owner, "/api/debts/" + loan)
                                + "}");
        ApiResponse overDetermined =
                owner.patch(
                        "/api/debts/" + loan,
                        "{\"payment\":\"300.00\",\"monthsLeft\":40,\"effectiveMonth\":\"2027-03\","
                                + "\"version\":"
                                + versionOf(owner, "/api/debts/" + loan)
                                + "}");

        ApiResponse debtIdle =
                owner.patch(
                        "/api/debts/" + loan,
                        "{\"effectiveMonth\":\"2027-03\",\"version\":"
                                + versionOf(owner, "/api/debts/" + loan)
                                + "}");
        assertThat(debtIdle.status()).isEqualTo(400);
        assertThat(debtIdle.stringField("code")).isEqualTo("validation-failed");
        assertThat(debtIdle.body()).contains("effectiveMonth");
        assertThat(idle.status()).isEqualTo(400);
        assertThat(idle.body()).contains("effectiveFrom");
        assertThat(ancient.status()).isEqualTo(400);
        assertThat(malformed.status()).isEqualTo(400);
        assertThat(debtAncient.status()).isEqualTo(400);
        assertThat(overDetermined.status())
                .as("every row keeps the degrees-of-freedom rule, a future one too")
                .isEqualTo(422);
        assertThat(overDetermined.stringField("code")).isEqualTo("terms-over-determined");
        assertThat(JSON.readTree(owner.get("/api/bills/" + water + "/terms").body())).hasSize(1);
        assertThat(JSON.readTree(owner.get("/api/debts/" + loan + "/terms").body())).hasSize(1);
    }

    @Test
    void another_households_terms_are_not_found_and_a_viewer_reads_but_never_removes() {
        Household household = seedHousehold();
        // Phones are issued at real time: a token expires after it is created, and the database
        // stamps its creation with the real clock.
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        ApiClient ownerPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID water = bill(owner, "Water", "40.00", 15);
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-06-01", "12.000", "100.00");
        patchBill(owner, water, "\"expectedAmount\":\"45.00\",\"effectiveFrom\":\"2026-10-01\"");
        owner.patch(
                "/api/debts/" + loan,
                "{\"minimumPayment\":\"120.00\",\"effectiveMonth\":\"2026-10\",\"version\":"
                        + versionOf(owner, "/api/debts/" + loan)
                        + "}");
        UUID billRow = secondRow(owner, "/api/bills/" + water + "/terms");
        UUID debtRow = secondRow(owner, "/api/debts/" + loan + "/terms");

        // Another household's bill, debt and rows, written around the application.
        UUID elsewhere = anotherHousehold();
        UUID theirBill = UUID.randomUUID();
        UUID theirDebt = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month)"
                        + " VALUES (?, ?, 'Their water', 12.00, 'MONTHLY', 3)",
                theirBill,
                elsewhere);
        jdbc.update(
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, 'Their Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'GBP', 20.000,"
                        + " 25.00, 4321.00, DATE '2026-04-01', 'CONFIRMED')",
                theirDebt,
                elsewhere);
        backfillTerms();
        UUID theirBillRow =
                jdbc.queryForObject(
                        "SELECT id FROM bill_terms WHERE bill_id = ?", UUID.class, theirBill);
        UUID theirDebtRow =
                jdbc.queryForObject(
                        "SELECT id FROM debt_terms WHERE debt_id = ?", UUID.class, theirDebt);

        // Their bill and debt are not ours to list; their row id is not ours to remove, whether it
        // is named under their bill or under ours.
        assertThat(owner.get("/api/bills/" + theirBill + "/terms").status()).isEqualTo(404);
        assertThat(owner.get("/api/debts/" + theirDebt + "/terms").status()).isEqualTo(404);
        assertThat(owner.delete("/api/bills/" + theirBill + "/terms/" + theirBillRow).status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/bills/" + water + "/terms/" + theirBillRow).status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/debts/" + theirDebt + "/terms/" + theirDebtRow).status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/debts/" + loan + "/terms/" + theirDebtRow).status())
                .isEqualTo(404);
        // And a row of our own bill is not removable through our own debt, or the other way.
        assertThat(owner.delete("/api/debts/" + loan + "/terms/" + billRow).status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/bills/" + water + "/terms/" + debtRow).status())
                .isEqualTo(404);
        assertThat(count("bill_terms", elsewhere)).isEqualTo(1);
        assertThat(count("debt_terms", elsewhere)).isEqualTo(1);

        // A viewer reads on both transports and writes on neither.
        for (ApiClient reader : List.of(household.viewer(), viewerPhone)) {
            assertThat(reader.get("/api/bills/" + water + "/terms").status()).isEqualTo(200);
            assertThat(reader.get("/api/debts/" + loan + "/terms").status()).isEqualTo(200);
            assertThat(reader.delete("/api/bills/" + water + "/terms/" + billRow).status())
                    .isEqualTo(403);
            assertThat(reader.delete("/api/debts/" + loan + "/terms/" + debtRow).status())
                    .isEqualTo(403);
        }
        assertThat(anonymous().get("/api/bills/" + water + "/terms").status()).isEqualTo(401);
        assertThat(owner.get("/api/bills/" + water + "/terms").body())
                .isEqualTo(viewerPhone.get("/api/bills/" + water + "/terms").body());

        // A browser without its CSRF token is turned away from a removal; a phone, which carries
        // no ambient credential, is not asked for one.
        assertThat(
                        household
                                .owner()
                                .withoutCsrfToken()
                                .delete("/api/bills/" + water + "/terms/" + billRow)
                                .status())
                .isEqualTo(403);
        assertThat(
                        count(
                                "bill_terms",
                                jdbc.queryForObject(
                                        "SELECT id FROM households WHERE name <> 'Elsewhere'",
                                        UUID.class)))
                .isEqualTo(2);
        assertThat(ownerPhone.delete("/api/bills/" + water + "/terms/" + billRow).status())
                .isEqualTo(204);
        assertThat(household.member().delete("/api/debts/" + loan + "/terms/" + debtRow).status())
                .isEqualTo(204);
    }

    // --------------------------------------------------------------------------------- database

    @Test
    void a_settled_debt_keeps_its_terms_and_a_browser_without_its_token_cannot_remove_one() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID loan =
                debt(owner, "Loan", "INSTALLMENT", "10000.00", "2026-06-01", "12.000", "100.00");
        owner.patch(
                "/api/debts/" + loan,
                "{\"minimumPayment\":\"120.00\",\"effectiveMonth\":\"2026-10\",\"version\":"
                        + versionOf(owner, "/api/debts/" + loan)
                        + "}");
        UUID row = secondRow(owner, "/api/debts/" + loan + "/terms");

        jdbc.update("UPDATE debts SET paid_off_at = now() WHERE id = ?", loan);
        ApiResponse refused = owner.delete("/api/debts/" + loan + "/terms/" + row);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("debt-paid-off");
        assertThat(JSON.readTree(owner.get("/api/debts/" + loan + "/terms").body())).hasSize(2);
        assertThat(owner.withoutCsrfToken().delete("/api/debts/" + loan + "/terms/" + row).status())
                .isEqualTo(403);
    }

    @Test
    void the_database_holds_each_rule_beside_the_application() {
        seedHousehold();
        UUID household = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        UUID elsewhere = anotherHousehold();
        UUID debt = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, 'Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'GBP', 20.000,"
                        + " 25.00, 4321.00, DATE '2026-04-01', 'CONFIRMED')",
                debt,
                household);
        jdbc.update(
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month)"
                        + " VALUES (?, ?, 'Water', 12.00, 'MONTHLY', 3)",
                bill,
                household);
        backfillTerms();

        // One undated row per parent, and one per start.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " minimum_payment) VALUES (gen_random_uuid(),"
                                                + " ?, ?, 5)",
                                        household,
                                        debt))
                .hasMessageContaining("ux_debt_terms_debt_effective_month");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bill_terms (id, household_id, bill_id,"
                                                + " expected_amount, amount_varies) VALUES"
                                                + " (gen_random_uuid(), ?, ?, 5, false)",
                                        household,
                                        bill))
                .hasMessageContaining("ux_bill_terms_bill_effective_from");
        // The composite foreign keys: terms cannot belong to another household's parent.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " effective_month, minimum_payment) VALUES"
                                                + " (gen_random_uuid(), ?, ?, DATE '2027-01-01', 5)",
                                        elsewhere,
                                        debt))
                .hasMessageContaining("fk_debt_terms_debt");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bill_terms (id, household_id, bill_id,"
                                                + " effective_from, expected_amount, amount_varies)"
                                                + " VALUES (gen_random_uuid(), ?, ?,"
                                                + " DATE '2027-01-01', 5, false)",
                                        elsewhere,
                                        bill))
                .hasMessageContaining("fk_bill_terms_bill");
        // The checks the columns have, per row.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " effective_month, apr, payment, months_left,"
                                                + " minimum_payment) VALUES (gen_random_uuid(), ?,"
                                                + " ?, DATE '2027-01-01', 5, 100, 12, 5)",
                                        household,
                                        debt))
                .hasMessageContaining("ck_debt_terms_degrees_of_freedom");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " effective_month, apr, minimum_payment) VALUES"
                                                + " (gen_random_uuid(), ?, ?, DATE '2027-01-01',"
                                                + " -0.001, 5)",
                                        household,
                                        debt))
                .hasMessageContaining("ck_debt_terms_apr");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " effective_month, minimum_payment) VALUES"
                                                + " (gen_random_uuid(), ?, ?, DATE '2027-01-15', 5)",
                                        household,
                                        debt))
                .hasMessageContaining("ck_debt_terms_effective_month");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO debt_terms (id, household_id, debt_id,"
                                                + " effective_month, minimum_payment) VALUES"
                                                + " (gen_random_uuid(), ?, ?, DATE '2027-01-01',"
                                                + " -1)",
                                        household,
                                        debt))
                .hasMessageContaining("ck_debt_terms_minimum_payment");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bill_terms (id, household_id, bill_id,"
                                                + " effective_from, expected_amount, amount_varies,"
                                                + " tolerance) VALUES (gen_random_uuid(), ?, ?,"
                                                + " DATE '2027-01-01', 5, false, 1)",
                                        household,
                                        bill))
                .hasMessageContaining("ck_bill_terms_tolerance");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bill_terms (id, household_id, bill_id,"
                                                + " effective_from, expected_amount, amount_varies)"
                                                + " VALUES (gen_random_uuid(), ?, ?,"
                                                + " DATE '2027-01-01', -5, false)",
                                        household,
                                        bill))
                .hasMessageContaining("ck_bill_terms_amount");

        // Deleting the parent takes its terms with it.
        jdbc.update("DELETE FROM debts WHERE id = ?", debt);
        jdbc.update("DELETE FROM bills WHERE id = ?", bill);
        assertThat(count("debt_terms", household)).isZero();
        assertThat(count("bill_terms", household)).isZero();
    }

    // -------------------------------------------------------------------------------- upgrade

    /**
     * What an install upgrading across {@code V49} sees (ADR-0056). The demo household is seeded,
     * every figure captured, and its terms removed and written again by {@code V49}'s own backfill
     * statements, run from the migration file: one undated row per bill and debt, from today's
     * columns. Every summary, ladder row and history is then the same to the cent. The migration
     * itself, from {@code V48}'s schema and rows, is {@code BillAndDebtTermsUpgradeIT}.
     */
    @Test
    void the_backfill_gives_every_bill_and_debt_one_undated_row_and_every_figure_is_unchanged()
            throws Exception {
        Mortgage seed = seedTheMortgage();
        job.rebuildStale();
        Captured before = capture(seed);
        // The rows as the application wrote them: the first is the undated one the backfill gives.
        assertThat(count("bill_terms", seed.householdId())).isEqualTo(1);
        assertThat(count("debt_terms", seed.householdId())).isEqualTo(3);

        jdbc.update("DELETE FROM bill_terms");
        jdbc.update("DELETE FROM debt_terms");
        for (String statement : V49.backfillStatements()) {
            jdbc.update(statement);
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM bills", Long.class))
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM bill_terms", Long.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class))
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM debt_terms", Long.class));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_terms WHERE effective_month IS NULL",
                                Long.class))
                .isEqualTo(3);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_terms WHERE effective_from IS NULL",
                                Long.class))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_terms t JOIN debts d ON d.id = t.debt_id"
                                        + " WHERE t.minimum_payment = d.minimum_payment"
                                        + " AND t.apr IS NOT DISTINCT FROM d.apr"
                                        + " AND t.escrow_per_payment IS NOT DISTINCT FROM"
                                        + " d.escrow_per_payment",
                                Long.class))
                .as("every row is today's columns")
                .isEqualTo(3);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT from_day IS NULL FROM net_worth_dirty WHERE household_id = ?",
                                Boolean.class,
                                seed.householdId()))
                .as("the migration marks every household for a full rebuild")
                .isTrue();

        job.rebuildStale();
        Captured after = capture(seed);
        assertThat(after.summaries()).isEqualTo(before.summaries());
        assertThat(after.schedules()).isEqualTo(before.schedules());
        assertThat(after.netWorth()).isEqualTo(before.netWorth());
        assertThat(after.planHistory()).isEqualTo(before.planHistory());
        assertThat(after.plan()).isEqualTo(before.plan());
    }

    // ------------------------------------------------------------------------------ the helpers

    private record Mortgage(
            Household household, UUID householdId, UUID bill, UUID mortgage, UUID visa, UUID car) {}

    private record Captured(
            Map<String, String> summaries,
            Map<UUID, Map<String, JsonNode>> schedules,
            String netWorth,
            String planHistory,
            String plan) {}

    /** The owner's shape, under one plan with a $250.00 extra, at the demo household's today. */
    private Mortgage seedTheMortgage() {
        Household household = seedHousehold();
        clock.moveTo(DEMO_TODAY);
        ApiClient owner = household.owner();
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        UUID checking = createAccount(owner, "Everyday Checking", "4417");
        for (String[] row :
                new String[][] {
                    {"2026-04-05", "3000.00"}, {"2026-05-02", "-1200.50"},
                    {"2026-06-15", "3000.00"}, {"2026-07-03", "-900.00"}
                }) {
            createTransaction(owner, checking, row[0], row[1], null);
        }
        jdbc.update("UPDATE accounts SET created_at = TIMESTAMPTZ '2026-01-01 09:00:00+00'");

        UUID bill = bill(owner, "Mortgage payment", "2100.00", 1);
        ApiResponse mortgageResponse =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                         "balance":"218454.93","balanceDate":"2026-08-01","apr":"5.625",
                         "minimumPayment":"1346.68","escrowPerPayment":"600.00",
                         "billId":"%s"}
                        """
                                .formatted(bill));
        assertThat(mortgageResponse.status()).as(mortgageResponse.body()).isEqualTo(201);
        UUID mortgage = UUID.fromString(mortgageResponse.stringField("id"));
        UUID visa = debt(owner, "Visa", "CREDIT_CARD", "4200.00", "2026-08-01", "22.900", "120.00");
        UUID car =
                debt(owner, "Car loan", "INSTALLMENT", "9000.00", "2026-08-01", "6.400", "310.00");
        ApiResponse plan =
                owner.put(
                        "/api/debt-plan",
                        "{\"strategy\":\"AVALANCHE\",\"extraAmount\":\"250.00\",\"version\":0}");
        assertThat(plan.status()).as(plan.body()).isEqualTo(200);
        // The plan started in May and the household's net worth history with its first account.
        jdbc.update(
                "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                        + " monthly_amount, currency) VALUES (gen_random_uuid(), ?,"
                        + " TIMESTAMPTZ '2026-06-15 09:00:00+00', 'AVALANCHE', 1500.00, 'GBP')",
                householdId);
        return new Mortgage(household, householdId, bill, mortgage, visa, car);
    }

    private Captured capture(Mortgage seed) {
        ApiClient owner = seed.household().owner();
        Map<String, String> summaries = new LinkedHashMap<>();
        for (YearMonth month = YearMonth.of(2026, 1);
                !month.isAfter(YearMonth.of(2027, 6));
                month = month.plusMonths(1)) {
            ApiResponse summary = owner.get("/api/periods/" + month + "/summary");
            assertThat(summary.status()).as(summary.body()).isEqualTo(200);
            summaries.put(month.toString(), summary.body());
        }
        Map<UUID, Map<String, JsonNode>> schedules = new LinkedHashMap<>();
        for (UUID debt : List.of(seed.mortgage(), seed.visa(), seed.car())) {
            Map<String, JsonNode> rows = new TreeMap<>();
            for (JsonNode row : scheduleMonths(owner, debt)) {
                rows.put(row.get("month").asString(), row);
            }
            schedules.put(debt, rows);
        }
        return new Captured(
                summaries,
                schedules,
                owner.get("/api/net-worth/history?range=all").body(),
                owner.get("/api/debt-plan/history?range=all").body(),
                owner.get("/api/debt-plan").body());
    }

    private static List<JsonNode> scheduleMonthsOf(ApiResponse schedule) {
        List<JsonNode> months = new ArrayList<>();
        for (JsonNode year : JSON.readTree(schedule.body()).get("years")) {
            for (JsonNode month : year.get("months")) {
                months.add(month);
            }
        }
        return months;
    }

    private static List<JsonNode> scheduleMonths(ApiClient owner, UUID debt) {
        ApiResponse schedule = owner.get("/api/debts/" + debt + "/schedule");
        assertThat(schedule.status()).as(schedule.body()).isEqualTo(200);
        return scheduleMonthsOf(schedule);
    }

    private static JsonNode month(List<JsonNode> months, String month) {
        return months.stream()
                .filter(row -> row.get("month").asString().equals(month))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no row for " + month));
    }

    private static BigDecimal paid(Map<String, JsonNode> schedule, String month) {
        JsonNode row = schedule.get(month);
        assertThat(row).as("a row for %s among %s", month, schedule.keySet()).isNotNull();
        return new BigDecimal(row.get("paid").asString());
    }

    private static BigDecimal interest(BigDecimal balance, String apr) {
        return balance.multiply(new BigDecimal(apr))
                .divide(BigDecimal.valueOf(1200), 2, RoundingMode.HALF_EVEN);
    }

    /** What $10,000.00 is after four months at the rates, each paying the $100.00 minimum. */
    private static BigDecimal estimated(String may, String june, String july, String august) {
        BigDecimal balance = new BigDecimal("10000.00");
        for (String apr : List.of(may, june, july, august)) {
            balance = balance.add(interest(balance, apr)).subtract(new BigDecimal("100.00"));
        }
        return balance;
    }

    private BigDecimal estimate(ApiClient owner, UUID debt) {
        ApiResponse detail = owner.get("/api/debts/" + debt);
        assertThat(detail.stringField("balanceSource")).isEqualTo("ESTIMATED");
        return new BigDecimal(detail.stringField("balance"));
    }

    private Map<LocalDate, BigDecimal> debtsByDay(UUID householdId) {
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, debts FROM net_worth_points WHERE household_id = ?",
                        householdId)) {
            byDay.put(
                    ((java.sql.Date) row.get("day")).toLocalDate(), (BigDecimal) row.get("debts"));
        }
        return byDay;
    }

    private String debtMinimums(ApiClient owner, String period) {
        return owner.get("/api/periods/" + period + "/summary").stringField("debtMinimums");
    }

    private String occurrenceAmount(ApiClient owner, UUID bill, String period, String dueDate) {
        JsonNode response =
                JSON.readTree(owner.get("/api/bills/" + bill + "?period=" + period).body());
        for (JsonNode occurrence : response.get("occurrences")) {
            if (occurrence.get("dueDate").asString().equals(dueDate)) {
                return occurrence.get("expectedAmount").asString();
            }
        }
        throw new AssertionError("no occurrence on " + dueDate + " in " + response);
    }

    private static UUID secondRow(ApiClient owner, String path) {
        return UUID.fromString(JSON.readTree(owner.get(path).body()).get(1).get("id").asString());
    }

    /**
     * The row's own version: a debt's sits under {@code debt}, and a bill's occurrences carry one.
     */
    private static long versionOf(ApiClient owner, String path) {
        JsonNode body = JSON.readTree(owner.get(path).body());
        JsonNode row = body.has("debt") ? body.get("debt") : body;
        return row.get("version").asLong();
    }

    private ApiResponse patchBill(ApiClient owner, UUID bill, String fields) {
        long version = versionOf(owner, "/api/bills/" + bill + "?period=2026-08");
        return owner.patch("/api/bills/" + bill, "{" + fields + ",\"version\":" + version + "}");
    }

    private UUID bill(ApiClient owner, String name, String amount, int day) {
        ApiResponse created =
                owner.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, day));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID debt(
            ApiClient owner,
            String name,
            String type,
            String balance,
            String balanceDate,
            String apr,
            String minimum) {
        ApiResponse created =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"%s","type":"%s","balance":"%s","balanceDate":"%s",
                         "apr":"%s","minimumPayment":"%s"}
                        """
                                .formatted(
                                        name,
                                        "CREDIT_CARD".equals(type) ? "CREDIT_CARD" : "INSTALLMENT",
                                        "CREDIT_CARD".equals(type) ? "CREDIT_CARD" : "CAR_LOAN",
                                        balance,
                                        balanceDate,
                                        apr,
                                        minimum));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private long count(String table, UUID householdId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE household_id = ?",
                Long.class,
                householdId);
    }

    /** A second household, seeded around {@code uq_households_singleton} as the other ITs do. */
    private UUID anotherHousehold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Elsewhere', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                        });
        return household;
    }

    /** {@code V49}'s own backfill statements, read from the migration file. */
    private static final class V49 {

        static List<String> backfillStatements() throws java.io.IOException {
            String text;
            try (java.io.InputStream file =
                    V49.class.getResourceAsStream("/db/migration/V49__bill_and_debt_terms.sql")) {
                text =
                        new String(
                                java.util.Objects.requireNonNull(file).readAllBytes(),
                                java.nio.charset.StandardCharsets.UTF_8);
            }
            StringBuilder code = new StringBuilder();
            for (String line : text.split("\n")) {
                String trimmed = line.strip();
                if (!trimmed.startsWith("--")) {
                    code.append(line).append('\n');
                }
            }
            List<String> statements = new ArrayList<>();
            for (String statement : code.toString().split(";")) {
                String stripped = statement.strip();
                if (stripped.startsWith("INSERT INTO bill_terms")
                        || stripped.startsWith("INSERT INTO debt_terms")
                        || stripped.startsWith("INSERT INTO net_worth_dirty")) {
                    statements.add(stripped);
                }
            }
            assertThat(statements).as("the three backfill statements").hasSize(3);
            return statements;
        }
    }
}
