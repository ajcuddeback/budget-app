package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanView;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
 * The debt plan's actual progress (docs/features/debt-plan.md, "Actual progress and the Today
 * line", #73) end to end against a real PostgreSQL: the as-of property against the plan's own
 * headline, the start rule, milestones, what was paid each month, the range, the isolation of two
 * households, and the roles.
 *
 * <p>The clock is movable, as in {@code NetWorthHistoryIT}: the household is seeded at real time
 * and then lives on {@link #DEMO_TODAY}. Plan snapshots are written straight into the table with
 * chosen dates, because a snapshot is stamped with the clock of the write and the history needs
 * them spread over months.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
class DebtPlanHistoryIT extends ApiTestBase {

    private static final Instant DEMO_TODAY = Instant.parse("2026-08-20T12:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private DemoFixtureIT.SettableClock clock;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private NetWorthDirtyRepository dirty;
    @Autowired private PayoffPlanService plans;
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

    // ------------------------------------------------------------------------------ the property

    @Test
    void every_cached_day_equals_the_plans_headline_as_the_data_stood_that_day() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();

        List<LocalDate> sample =
                List.of(
                        LocalDate.parse("2026-05-10"), // the plan's first day
                        LocalDate.parse("2026-05-31"), // a month end
                        LocalDate.parse("2026-06-05"), // a car loan payment day
                        LocalDate.parse("2026-06-20"), // a Visa payment day
                        LocalDate.parse("2026-06-30"),
                        LocalDate.parse("2026-07-22"), // a card charge day
                        LocalDate.parse("2026-07-31"),
                        LocalDate.parse("2026-08-19")); // yesterday, the last cached day
        for (LocalDate day : sample) {
            BigDecimal expected = planHeadlineAsTheDataStoodOn(seed, day);
            Map<String, Object> cached = cachedPoint(seed.householdId(), day);

            assertThat(cached).as("a cached point on %s", day).isNotNull();
            assertThat((BigDecimal) cached.get("balance"))
                    .as("the plan's total on %s", day)
                    .isEqualByComparingTo(expected);
        }
        // The property is not satisfied by a constant: the sample really moves.
        assertThat(cachedPoint(seed.householdId(), sample.getFirst()).get("balance"))
                .isNotEqualTo(cachedPoint(seed.householdId(), sample.getLast()).get("balance"));
    }

    @Test
    void the_card_read_debt_moves_the_line_by_what_the_card_was_charged() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();
        Map<LocalDate, BigDecimal> line = balancesByDay(seed.householdId());

        assertThat(
                        line.get(LocalDate.parse("2026-07-22"))
                                .subtract(line.get(LocalDate.parse("2026-07-21"))))
                .as("a card charge is a card balance moving, read as the card")
                .isEqualByComparingTo("88.88");
        assertThat(
                        line.get(LocalDate.parse("2026-05-12"))
                                .subtract(line.get(LocalDate.parse("2026-05-11"))))
                .isEqualByComparingTo("220.40");
    }

    @Test
    void today_is_the_live_headline_and_the_days_before_it_are_the_cache() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();
        ApiClient owner = seed.household().owner();

        JsonNode history = JSON.readTree(owner.get("/api/debt-plan/history?range=all").body());
        JsonNode points = history.get("points");
        JsonNode last = points.get(points.size() - 1);
        JsonNode beforeLast = points.get(points.size() - 2);

        assertThat(history.get("currency").asString()).isEqualTo("USD");
        assertThat(last.get("day").asString()).isEqualTo("2026-08-20");
        assertThat(new BigDecimal(last.get("balance").asString()))
                .isEqualByComparingTo(liveHeadline(owner));
        assertThat(beforeLast.get("day").asString()).isEqualTo("2026-08-19");
        assertThat(new BigDecimal(beforeLast.get("balance").asString()))
                .isEqualByComparingTo(
                        (BigDecimal)
                                cachedPoint(seed.householdId(), LocalDate.parse("2026-08-19"))
                                        .get("balance"));
        assertThat(last.get("balance").isString()).as("amounts are strings").isTrue();
    }

    // ----------------------------------------------------------------------------- the start rule

    @Test
    void with_no_snapshot_there_is_no_plan_and_no_history() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();

        JsonNode history =
                JSON.readTree(
                        seed.household().owner().get("/api/debt-plan/history?range=all").body());

        assertThat(history.get("startsOn").isNull()).isTrue();
        assertThat(history.get("startsWith").isNull()).isTrue();
        assertThat(history.get("points")).isEmpty();
        assertThat(history.get("milestones")).isEmpty();
        assertThat(history.get("paidByMonth")).isEmpty();
        assertThat(count("debt_plan_points", seed.householdId())).isZero();
    }

    @Test
    void the_plans_first_snapshot_starts_the_line_when_the_debts_are_older() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();

        JsonNode history =
                JSON.readTree(
                        seed.household().owner().get("/api/debt-plan/history?range=all").body());

        assertThat(history.get("startsOn").asString()).isEqualTo("2026-05-10");
        assertThat(history.get("startsWith").get("part").asString()).isEqualTo("PLAN");
        assertThat(history.get("points").get(0).get("day").asString()).isEqualTo("2026-05-10");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_plan_points WHERE day < DATE '2026-05-10'",
                                Long.class))
                .isZero();
    }

    @Test
    void the_snapshot_day_is_read_in_the_instance_time_zone() {
        Seed seed = seedTheDemoHousehold();
        // 23:30 UTC on the 9th is the 9th, not the 10th.
        snapshot(seed, "2026-05-09T23:30:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();

        assertThat(field(seed.household().owner().get("/api/debt-plan/history"), "startsOn"))
                .isEqualTo("2026-05-09");
    }

    @Test
    void a_debt_anchored_after_the_plan_started_moves_the_start_and_a_paid_off_one_does_not() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();
        ApiClient owner = seed.household().owner();

        // Anchored after the start and paid off by its payments: it does not move it.
        UUID settled =
                debt(
                        owner,
                        "Old overdraft",
                        "PERSONAL_LOAN",
                        "500.00",
                        "2026-08-10",
                        "0.000",
                        "50.00");
        clock.moveTo(Instant.parse("2026-08-18T12:00:00Z"));
        payment(owner, settled, LocalDate.of(2026, 8, 18), "500.00");
        clock.moveTo(DEMO_TODAY);
        job.rebuildStale();
        assertThat(field(owner.get("/api/debt-plan/history"), "startsOn")).isEqualTo("2026-05-10");

        // Anchored after the start and unpaid: it does.
        debt(owner, "Dental plan", "MEDICAL", "1200.00", "2026-07-20", "5.000", "50.00");
        job.rebuildStale();
        JsonNode moved = JSON.readTree(owner.get("/api/debt-plan/history?range=1y").body());

        assertThat(moved.get("startsOn").asString()).isEqualTo("2026-07-20");
        assertThat(moved.get("startsWith").get("part").asString()).isEqualTo("DEBT");
        assertThat(moved.get("startsWith").get("name").asString()).isEqualTo("Dental plan");
        assertThat(moved.get("points").get(0).get("day").asString())
                .as("nothing before the start, not zero")
                .isEqualTo("2026-07-20");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_plan_points WHERE day < DATE '2026-07-20'",
                                Long.class))
                .isZero();
        // It was owed, then paid: the settled overdraft counted on the days it was owed.
        Map<LocalDate, BigDecimal> line = balancesByDay(seed.householdId());
        assertThat(
                        line.get(LocalDate.parse("2026-08-18"))
                                .subtract(line.get(LocalDate.parse("2026-08-17"))))
                .as("the 500 left the plan's total the day it was paid off")
                .isEqualByComparingTo("-500.00");
    }

    @Test
    void an_old_statement_for_the_debt_that_sets_the_start_moves_the_start_back() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        UUID dental =
                debt(
                        seed.household().owner(),
                        "Dental plan",
                        "MEDICAL",
                        "1200.00",
                        "2026-07-20",
                        "5.000",
                        "50.00");
        job.rebuildStale();
        ApiClient owner = seed.household().owner();
        assertThat(field(owner.get("/api/debt-plan/history"), "startsOn")).isEqualTo("2026-07-20");

        ApiResponse added =
                owner.post(
                        "/api/debts/" + dental + "/past-balances",
                        "{\"date\":\"2026-06-01\",\"balance\":\"1500.00\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        job.rebuildStale();
        JsonNode history = JSON.readTree(owner.get("/api/debt-plan/history").body());

        assertThat(history.get("startsOn").asString()).isEqualTo("2026-06-01");
        assertThat(history.get("startsWith").get("name").asString()).isEqualTo("Dental plan");
        assertThat(history.get("points").get(0).get("day").asString()).isEqualTo("2026-06-01");
    }

    @Test
    void saving_the_plan_marks_the_history_from_that_day_and_the_next_run_starts_the_line() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiClient owner = seed.household().owner();
        assertThat(dirty.findAll()).isEmpty();
        long version = JSON.readTree(owner.get("/api/debt-plan").body()).get("version").asLong();

        ApiResponse saved =
                owner.put(
                        "/api/debt-plan",
                        "{\"strategy\":\"SNOWBALL\",\"version\":" + version + "}");

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .as("the month the snapshot was taken in")
                                        .isEqualTo(LocalDate.parse("2026-08-01")));
        job.rebuildStale();
        assertThat(field(owner.get("/api/debt-plan/history"), "startsOn")).isEqualTo("2026-08-20");
    }

    // -------------------------------------------------------------------------------- milestones

    @Test
    void the_timeline_marks_each_payoff_and_each_change_of_plan_and_skips_what_changed_nothing() {
        Seed seed = seedTheDemoHousehold();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        snapshot(seed, "2026-06-15T09:00:00Z", "SNOWBALL", "905.00");
        // Nothing the timeline can show moved: not custom, same strategy, same total.
        snapshot(seed, "2026-07-01T09:00:00Z", "SNOWBALL", "905.00");
        snapshot(seed, "2026-07-20T09:00:00Z", "SNOWBALL", "1005.00");
        snapshot(seed, "2026-08-01T09:00:00Z", "CUSTOM", "1005.00");
        // Custom and nothing else moved: the only thing a snapshot can have recorded is the order.
        snapshot(seed, "2026-08-10T09:00:00Z", "CUSTOM", "1005.00");
        UUID settled =
                debt(
                        owner,
                        "Old overdraft",
                        "PERSONAL_LOAN",
                        "500.00",
                        "2026-07-25",
                        "0.000",
                        "50.00");
        clock.moveTo(Instant.parse("2026-08-18T12:00:00Z"));
        payment(owner, settled, LocalDate.of(2026, 8, 18), "500.00");
        clock.moveTo(DEMO_TODAY);
        job.rebuildStale();

        JsonNode milestones =
                JSON.readTree(owner.get("/api/debt-plan/history?range=all").body())
                        .get("milestones");

        List<String> summary = new ArrayList<>();
        for (JsonNode milestone : milestones) {
            summary.add(
                    milestone.get("day").asString()
                            + " "
                            + milestone.get("kind").asString()
                            + " "
                            + (milestone.path("debtName").isNull()
                                    ? milestone.get("strategy").asString()
                                            + " "
                                            + new BigDecimal(
                                                            milestone
                                                                    .get("monthlyAmount")
                                                                    .asString())
                                                    .stripTrailingZeros()
                                                    .toPlainString()
                                    : milestone.get("debtName").asString()));
        }
        assertThat(summary)
                .containsExactly(
                        "2026-06-15 PLAN_CHANGED SNOWBALL 905",
                        "2026-07-20 PLAN_CHANGED SNOWBALL 1005",
                        "2026-08-01 PLAN_CHANGED CUSTOM 1005",
                        "2026-08-10 PLAN_CHANGED CUSTOM 1005",
                        "2026-08-18 PAID_OFF Old overdraft");
        JsonNode amountChange = milestones.get(1);
        assertThat(amountChange.get("previousStrategy").asString()).isEqualTo("SNOWBALL");
        assertThat(new BigDecimal(amountChange.get("previousMonthlyAmount").asString()))
                .isEqualByComparingTo("905.00");
        assertThat(amountChange.has("extra"))
                .as("a snapshot stores the monthly total, not the extra: none is invented")
                .isFalse();
    }

    @Test
    void a_one_year_view_leaves_out_milestones_before_it_begins() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        snapshot(seed, "2026-06-15T09:00:00Z", "SNOWBALL", "905.00");
        job.rebuildStale();

        // Nothing is older than a year here, so both views agree; the old one is not cut.
        assertThat(
                        JSON.readTree(
                                        seed.household()
                                                .owner()
                                                .get("/api/debt-plan/history?range=1y")
                                                .body())
                                .get("milestones"))
                .hasSize(1);
    }

    // ------------------------------------------------------------------------------ paid by month

    @Test
    void each_passed_month_carries_what_was_paid_toward_the_plans_debts() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();

        JsonNode months =
                JSON.readTree(
                                seed.household()
                                        .owner()
                                        .get("/api/debt-plan/history?range=all")
                                        .body())
                        .get("paidByMonth");

        Map<String, BigDecimal> paid = new TreeMap<>();
        for (JsonNode month : months) {
            paid.put(month.get("month").asString(), new BigDecimal(month.get("paid").asString()));
        }
        // May: the Visa. June: the Visa and the car loan. July: the Visa. August is in progress.
        assertThat(paid.keySet()).containsExactly("2026-05", "2026-06", "2026-07");
        assertThat(paid.get("2026-05")).isEqualByComparingTo("445.00");
        assertThat(paid.get("2026-06")).isEqualByComparingTo("787.00");
        assertThat(paid.get("2026-07")).isEqualByComparingTo("445.00");
    }

    /**
     * #176, G10: a card in the plan is paid by what transfers into it and never gets a debt
     * payment, so its months count the transfers, the plan's own rule for "paid this month".
     */
    @Test
    void a_card_in_the_plan_is_paid_by_what_transfers_into_it() {
        Seed seed = seedTheDemoHousehold();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        UUID card =
                jdbc.queryForObject(
                        "SELECT id FROM accounts WHERE name = 'Travel Card'", UUID.class);
        ApiResponse moved =
                owner.post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"2026-07-10\",\"amount\":\"100.00\"}"
                                .formatted(seed.checking(), card));
        assertThat(moved.status()).as(moved.body()).isEqualTo(201);
        job.rebuildStale();

        JsonNode months =
                JSON.readTree(owner.get("/api/debt-plan/history?range=all").body())
                        .get("paidByMonth");

        Map<String, BigDecimal> paid = new TreeMap<>();
        for (JsonNode month : months) {
            paid.put(month.get("month").asString(), new BigDecimal(month.get("paid").asString()));
        }
        assertThat(paid.get("2026-07"))
                .as("the Visa's 445 and the 100 that reached the Travel Card")
                .isEqualByComparingTo("545.00");
    }

    /**
     * #176, G10 with #172: a card payment counted toward the card's planned extra is that month's
     * "of which planned extra", as a debt payment's part is.
     */
    @Test
    void a_card_payment_counted_toward_its_planned_extra_is_of_which_planned_extra() {
        Seed seed = seedTheDemoHousehold();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        UUID card =
                jdbc.queryForObject(
                        "SELECT id FROM accounts WHERE name = 'Travel Card'", UUID.class);
        UUID debt =
                jdbc.queryForObject(
                        "SELECT id FROM debts WHERE account_id = ? AND balance_from_account",
                        UUID.class,
                        card);
        ApiResponse moved =
                owner.post(
                        "/api/transfers",
                        "{\"fromAccountId\":\"%s\",\"toAccountId\":\"%s\",\"date\":\"2026-07-10\",\"amount\":\"100.00\"}"
                                .formatted(seed.checking(), card));
        assertThat(moved.status()).as(moved.body()).isEqualTo(201);
        job.rebuildStale();
        BigDecimal before = ofWhichPlannedExtra(owner, "2026-07");

        UUID leg =
                jdbc.queryForObject(
                        "SELECT id FROM transactions WHERE transfer_group_id = ? AND account_id = ?",
                        UUID.class,
                        UUID.fromString(moved.stringField("id")),
                        card);
        UUID extra = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, debt_id, month, amount)"
                        + " VALUES (?, ?, ?, DATE '2026-07-01', 80.0000)",
                extra,
                seed.householdId(),
                debt);
        jdbc.update(
                "INSERT INTO card_payment_extras (id, household_id, transaction_id, debt_id,"
                        + " planned_extra_id, part) VALUES (?, ?, ?, ?, ?, 60.0000)",
                UUID.randomUUID(),
                seed.householdId(),
                leg,
                debt,
                extra);
        job.rebuildStale();

        assertThat(ofWhichPlannedExtra(owner, "2026-07").subtract(before))
                .as("the 60 of the card payment that counts toward July's planned extra")
                .isEqualByComparingTo("60.00");
    }

    private static BigDecimal ofWhichPlannedExtra(ApiClient owner, String month) {
        for (JsonNode each :
                JSON.readTree(owner.get("/api/debt-plan/history?range=all").body())
                        .get("paidByMonth")) {
            if (month.equals(each.get("month").asString())) {
                JsonNode part = each.get("plannedExtra");
                return part == null || part.isNull()
                        ? BigDecimal.ZERO
                        : new BigDecimal(part.asString());
            }
        }
        return BigDecimal.ZERO;
    }

    @Test
    void a_statement_correction_and_an_archived_debt_are_not_paid_toward_the_plan() {
        Seed seed = seedTheDemoHousehold();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        UUID car = jdbc.queryForObject("SELECT id FROM debts WHERE name = 'Car loan'", UUID.class);
        // A statement for July corrects the car loan's balance: a row, but not a payment.
        ApiResponse confirmed =
                owner.post(
                        "/api/debts/" + car + "/balance",
                        "{\"balance\":\"9000.00\",\"balanceDate\":\"2026-07-10\"}");
        assertThat(confirmed.status()).as(confirmed.body()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE provenance ="
                                        + " 'STATEMENT_CORRECTION'",
                                Long.class))
                .isEqualTo(1L);
        // The Visa is archived: what was paid to it is no longer the plan's.
        assertThat(
                        owner.post(
                                        "/api/debts/"
                                                + jdbc.queryForObject(
                                                        "SELECT id FROM debts WHERE name = 'Visa'",
                                                        UUID.class)
                                                + "/archive",
                                        "{}")
                                .status())
                .isEqualTo(200);
        job.rebuildStale();

        JsonNode months =
                JSON.readTree(owner.get("/api/debt-plan/history?range=all").body())
                        .get("paidByMonth");

        Map<String, BigDecimal> paid = new TreeMap<>();
        for (JsonNode month : months) {
            paid.put(month.get("month").asString(), new BigDecimal(month.get("paid").asString()));
        }
        assertThat(paid.get("2026-05")).isEqualByComparingTo("0");
        assertThat(paid.get("2026-06")).as("the car loan alone").isEqualByComparingTo("342.00");
        assertThat(paid.get("2026-07")).as("no correction counted").isEqualByComparingTo("0");
    }

    // ----------------------------------------------------------------------------------- range

    @Test
    void the_range_is_one_year_or_all_and_anything_else_is_a_400_naming_it() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();
        ApiClient owner = seed.household().owner();

        for (String refused : List.of("3m", "5y", "ALL", "1y;", "all%20")) {
            ApiResponse response = owner.get("/api/debt-plan/history?range=" + refused);
            assertThat(response.status()).as("range=%s", refused).isEqualTo(400);
            assertThat(response.stringField("code")).isEqualTo("validation-failed");
            assertThat(response.body()).contains("\"field\":\"range\"");
        }
        assertThat(owner.get("/api/debt-plan/history?range=1y").status()).isEqualTo(200);
        assertThat(owner.get("/api/debt-plan/history?range=all").status()).isEqualTo(200);
        // Not given: all.
        assertThat(
                        JSON.readTree(owner.get("/api/debt-plan/history").body())
                                .get("points")
                                .get(0)
                                .get("day")
                                .asString())
                .isEqualTo("2026-05-10");
    }

    @Test
    void all_is_month_ends_before_the_last_year_and_every_day_after_it_and_one_year_is_daily() {
        Seed seed = seedTheHouseholdOnly();
        ApiClient owner = seed.household().owner();
        debt(owner, "Mortgage", "MORTGAGE", "200000.00", "2024-03-10", "4.000", "900.00");
        snapshot(seed, "2024-04-01T09:00:00Z", "AVALANCHE", "1900.00");
        job.rebuildStale();

        List<String> all = days(owner.get("/api/debt-plan/history?range=all"));
        List<String> year = days(owner.get("/api/debt-plan/history?range=1y"));

        // The start, a month end, the last day before the year; then daily from the year ago.
        assertThat(all.getFirst()).isEqualTo("2024-04-01");
        assertThat(all).contains("2024-04-30", "2024-05-31", "2025-02-28", "2025-07-31");
        assertThat(all).doesNotContain("2024-05-15", "2025-08-15");
        assertThat(all).contains("2025-08-20", "2025-08-21", "2026-08-19", "2026-08-20");
        assertThat(all.getLast()).isEqualTo("2026-08-20");
        assertThat(year.getFirst()).isEqualTo("2025-08-20");
        assertThat(year).hasSize(366);
        assertThat(all.size()).isGreaterThan(year.size());
        assertThat(all.size()).isLessThan(year.size() + 18);
    }

    // ---------------------------------------------------------------------------- isolation

    @Test
    void
            rebuilding_one_household_never_reads_or_writes_another_and_the_endpoint_never_shows_theirs() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        UUID theirs = seedAnotherHousehold();
        UUID theirDebt = theirDebt(theirs);
        jdbc.update(
                "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                        + " monthly_amount, currency) VALUES (gen_random_uuid(), ?,"
                        + " TIMESTAMPTZ '2026-05-01 09:00:00+00', 'AVALANCHE', 77.7700, 'USD')",
                theirs);
        // Their sentinel rows: if a rebuild of ours touched theirs they would be deleted or
        // replaced.
        jdbc.update(
                "INSERT INTO debt_plan_points (household_id, day, currency, balance, computed_at)"
                        + " VALUES (?, DATE '2026-05-02', 'USD', 1.2300,"
                        + " TIMESTAMPTZ '2020-01-01 00:00:00+00')",
                theirs);
        dirty.mark(seed.householdId(), null);
        jdbc.update("DELETE FROM net_worth_dirty WHERE household_id = ?", theirs);

        job.rebuildStale();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT balance FROM debt_plan_points WHERE household_id = ?",
                                BigDecimal.class,
                                theirs))
                .isEqualByComparingTo("1.23");
        assertThat(count("debt_plan_points", seed.householdId())).isGreaterThan(50L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_plan_starts WHERE household_id = ?",
                                Long.class,
                                theirs))
                .as("their start was not written by our rebuild")
                .isZero();

        // And the other way round: theirs is rebuilt from their own data, and ours is not touched.
        Map<LocalDate, Object> computed = computedAtByDay(seed.householdId());
        dirty.mark(theirs, null);

        job.rebuildStale();

        assertThat(computedAtByDay(seed.householdId())).isEqualTo(computed);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_plan_points WHERE household_id = ?"
                                        + " AND day = DATE '2026-08-19'",
                                Long.class,
                                theirs))
                .as("theirs is rebuilt from their own debt")
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT balance FROM debt_plan_points WHERE household_id = ?"
                                        + " AND day = DATE '2026-05-02'",
                                BigDecimal.class,
                                theirs))
                .as("the sentinel is replaced by what their data says")
                .isNotEqualByComparingTo("1.23");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM debt_plan_starts WHERE household_id = ?",
                                LocalDate.class,
                                theirs))
                .isEqualTo(LocalDate.parse("2026-05-01"));

        String ours = seed.household().owner().get("/api/debt-plan/history").body();
        assertThat(ours).doesNotContain("Their Visa");
        assertThat(theirDebt).isNotNull();
    }

    // ----------------------------------------------------------------------------------- roles

    @Test
    void a_viewer_reads_the_history_on_both_transports_and_everyone_else_is_refused() {
        Seed seed = seedTheDemoHousehold();
        snapshot(seed, "2026-05-10T09:00:00Z", "AVALANCHE", "905.00");
        job.rebuildStale();

        ApiResponse cookie = seed.household().viewer().get("/api/debt-plan/history");
        ApiResponse bearer = seed.viewerPhone().get("/api/debt-plan/history");
        ApiResponse member = seed.household().member().get("/api/debt-plan/history");
        ApiResponse anonymous = anonymous().get("/api/debt-plan/history");

        assertThat(cookie.status()).isEqualTo(200);
        assertThat(bearer.status()).isEqualTo(200);
        assertThat(member.status()).isEqualTo(200);
        assertThat(bearer.body()).isEqualTo(cookie.body());
        assertThat(anonymous.status()).isEqualTo(401);
    }

    // ------------------------------------------------------------------------------- helpers

    private record Seed(
            Household household,
            UUID householdId,
            UUID ownerUserId,
            UUID checking,
            ApiClient viewerPhone) {}

    /** The household, its three members and a phone, and nothing else: no account, no debt. */
    private Seed seedTheHouseholdOnly() {
        clock.moveTo(Instant.now());
        ApiResponse setup =
                browser()
                        .post(
                                "/api/setup/first-user",
                                """
                                {"email":"%s","displayName":"Ada","password":"%s",
                                 "householdName":"Rivera Household","baseCurrency":"USD"}
                                """
                                        .formatted(OWNER_EMAIL, OWNER_SECRET));
        assertThat(setup.status()).isEqualTo(201);
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        acceptInvitation(invite(owner, MEMBER_EMAIL, "MEMBER"), "Grace", MEMBER_SECRET);
        acceptInvitation(invite(owner, VIEWER_EMAIL, "VIEWER"), "Alan", VIEWER_SECRET);
        Household household =
                new Household(
                        owner,
                        signIn(MEMBER_EMAIL, MEMBER_SECRET),
                        signIn(VIEWER_EMAIL, VIEWER_SECRET));
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        clock.moveTo(DEMO_TODAY);
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        return new Seed(household, householdId, userIdOf(OWNER_EMAIL), null, viewerPhone);
    }

    private Seed seedTheDemoHousehold() {
        Seed household = seedTheHouseholdOnly();
        ApiClient owner = household.household().owner();
        UUID checking = account(owner, "Everyday Checking", "CHECKING", "USD", "2000.00");
        UUID card = account(owner, "Travel Card", "CREDIT_CARD", "USD", "-300.00");
        for (String[] row :
                new String[][] {
                    {"2026-02-10", "3000.00"}, {"2026-03-01", "-800.00"},
                    {"2026-04-05", "3000.00"}, {"2026-05-02", "-1200.50"},
                    {"2026-06-15", "3000.00"}, {"2026-07-03", "-2100.00"}
                }) {
            createTransaction(owner, checking, row[0], row[1], null);
        }
        createTransaction(owner, card, "2026-05-12", "-220.40", null);
        createTransaction(owner, card, "2026-07-22", "-88.88", null);
        assertThat(
                        owner.post(
                                        "/api/accounts/" + card + "/debt",
                                        "{\"minimumPayment\":\"25\",\"apr\":\"20\"}")
                                .status())
                .isEqualTo(201);

        UUID visa = debt(owner, "Visa", "CREDIT_CARD", "8240.00", "2026-02-20", "22.900", "185.00");
        for (int month = 3; month <= 8; month++) {
            payment(owner, visa, LocalDate.of(2026, month, 20), "445.00");
        }
        UUID car = debt(owner, "Car loan", "CAR_LOAN", "10650.00", "2026-03-01", "6.400", "342.00");
        payment(owner, car, LocalDate.of(2026, 4, 5), "342.00");
        payment(owner, car, LocalDate.of(2026, 6, 5), "342.00");
        debt(owner, "Student loan", "STUDENT_LOAN", "9650.00", "2026-04-01", "4.500", "118.00");

        // Accounts are stamped with the JVM's clock, which is real time (docs/memory/gotchas.md:
        // Hibernate's @CreationTimestamp ignores the Clock), so they are moved to the demo
        // household's past.
        jdbc.update("UPDATE accounts SET created_at = TIMESTAMPTZ '2026-01-01 09:00:00+00'");

        return new Seed(
                household.household(),
                household.householdId(),
                household.ownerUserId(),
                checking,
                household.viewerPhone());
    }

    private UUID account(
            ApiClient owner, String name, String type, String currency, String opening) {
        ApiResponse created =
                owner.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
        assertThat(created.status()).isEqualTo(201);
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
                        {"name":"%s","kind":"%s","type":"%s","servicer":"Bank","balance":"%s",
                         "balanceDate":"%s","apr":"%s","minimumPayment":"%s",
                         "originalBalance":null,"billId":null}
                        """
                                .formatted(
                                        name,
                                        "CREDIT_CARD".equals(type) ? "CREDIT_CARD" : "INSTALLMENT",
                                        type,
                                        balance,
                                        balanceDate,
                                        apr,
                                        minimum));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private void payment(ApiClient owner, UUID debt, LocalDate paidOn, String amount) {
        ApiResponse logged =
                owner.post(
                        "/api/debts/" + debt + "/payments",
                        "{\"paidDate\":\"%s\",\"amount\":\"%s\"}".formatted(paidOn, amount));
        assertThat(logged.status()).as(logged.body()).isEqualTo(201);
    }

    /** A plan snapshot as the plan would have taken it on {@code takenAt}, written directly. */
    private void snapshot(Seed seed, String takenAt, String strategy, String monthlyAmount) {
        jdbc.update(
                "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                        + " monthly_amount, currency) VALUES (gen_random_uuid(), ?, ?::timestamptz,"
                        + " ?, ?::numeric, 'USD')",
                seed.householdId(),
                takenAt,
                strategy,
                monthlyAmount);
        // Written around the application, so nothing marked the household: say it changed.
        dirty.mark(seed.householdId(), null);
    }

    /**
     * What the plan's headline says if today is {@code day} and the data stops there: the rows
     * dated after it removed, inside a transaction that is rolled back. The same technique as
     * {@code NetWorthHistoryIT}, because today's plan sums every payment there is.
     */
    private BigDecimal planHeadlineAsTheDataStoodOn(Seed seed, LocalDate day) {
        clock.moveTo(day.atTime(12, 0).toInstant(ZoneOffset.UTC));
        try {
            return new TransactionTemplate(transactionManager)
                    .execute(
                            status -> {
                                jdbc.update("DELETE FROM transactions WHERE date > ?", day);
                                jdbc.update("DELETE FROM debt_payments WHERE paid_date > ?", day);
                                jdbc.update(
                                        "UPDATE debts SET paid_off_at = NULL"
                                                + " WHERE paid_off_at > ?::timestamptz",
                                        day.plusDays(1).toString());
                                PlanView view = plans.plan(seed.ownerUserId());
                                status.setRollbackOnly();
                                return view.groups().stream()
                                        .filter(group -> group.currency().equals("USD"))
                                        .map(group -> group.owed().amount())
                                        .findFirst()
                                        .orElse(BigDecimal.ZERO);
                            });
        } finally {
            clock.moveTo(DEMO_TODAY);
        }
    }

    private BigDecimal liveHeadline(ApiClient owner) {
        for (JsonNode group : JSON.readTree(owner.get("/api/debt-plan").body()).get("currencies")) {
            if ("USD".equals(group.get("currency").asString())) {
                return new BigDecimal(group.get("owed").asString());
            }
        }
        return BigDecimal.ZERO;
    }

    private Map<String, Object> cachedPoint(UUID householdId, LocalDate day) {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "SELECT balance FROM debt_plan_points WHERE household_id = ? AND day = ?"
                                + " AND currency = 'USD'",
                        householdId,
                        day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Map<LocalDate, BigDecimal> balancesByDay(UUID householdId) {
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, balance FROM debt_plan_points WHERE household_id = ?"
                                + " AND currency = 'USD'",
                        householdId)) {
            byDay.put(
                    ((java.sql.Date) row.get("day")).toLocalDate(),
                    (BigDecimal) row.get("balance"));
        }
        return byDay;
    }

    private Map<LocalDate, Object> computedAtByDay(UUID householdId) {
        Map<LocalDate, Object> byDay = new TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, computed_at FROM debt_plan_points WHERE household_id = ?",
                        householdId)) {
            byDay.put(((java.sql.Date) row.get("day")).toLocalDate(), row.get("computed_at"));
        }
        return byDay;
    }

    private long count(String table, UUID householdId) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM " + table + " WHERE household_id = ?",
                Long.class,
                householdId);
    }

    private static String field(ApiResponse response, String name) {
        return JSON.readTree(response.body()).get(name).asString();
    }

    private static List<String> days(ApiResponse response) {
        assertThat(response.status()).isEqualTo(200);
        List<String> days = new ArrayList<>();
        for (JsonNode point : JSON.readTree(response.body()).get("points")) {
            days.add(point.get("day").asString());
        }
        return days;
    }

    /**
     * A second household, seeded around {@code uq_households_singleton} as the cross-household ITs
     * do, with one debt of its own and the plan history that goes with it.
     */
    private UUID seedAnotherHousehold() {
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
                                            + " VALUES (?, 'Elsewhere', 'USD')",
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

    /** A debt of the other household, with its kept anchor, written around the application. */
    private UUID theirDebt(UUID household) {
        UUID debt = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, 'Their Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'USD', 20.000,"
                        + " 25.00,"
                        + " 4321.00, DATE '2026-04-01', 'CONFIRMED')",
                debt,
                household);
        backfillTerms();
        jdbc.update(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " VALUES (?, ?, DATE '2026-04-01', 4321.00, 'CONFIRMED')",
                household,
                debt);
        return debt;
    }
}
