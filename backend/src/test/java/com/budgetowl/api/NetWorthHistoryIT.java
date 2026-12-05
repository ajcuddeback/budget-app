package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.NetWorthService;
import com.budgetowl.common.Money;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.service.NetWorthHistoryChanged;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Net worth history (docs/features/net-worth-history.md, ADR-0055), end to end against a real
 * PostgreSQL: the as-of property, recomputing from a backdated change, where history starts, the
 * two-household isolation of the job and the endpoint, and the endpoint's contract.
 *
 * <p><b>The clock is movable</b>, as in {@code DemoFixtureIT}: the household is seeded at real time
 * (its invitations need it) and then lives on {@link #DEMO_TODAY}, because a debt payment is split
 * against today's balance and every figure here depends on the day.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NetWorthHistoryIT extends ApiTestBase {

    private static final Instant DEMO_TODAY = Instant.parse("2026-08-20T12:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TestConfiguration
    static class MovableClock {

        @Bean
        @Primary
        DemoFixtureIT.SettableClock netWorthClock() {
            return new DemoFixtureIT.SettableClock();
        }
    }

    @Autowired private DemoFixtureIT.SettableClock clock;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private NetWorthService netWorth;
    @Autowired private NetWorthDirtyRepository dirty;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private MetalPriceRepository metalPrices;
    @Autowired private ApplicationEventPublisher events;
    @Autowired private AccountRepository accountRepository;
    @Autowired private TransactionRepository transactionRepository;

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
    void every_cached_day_equals_net_worth_as_the_data_stood_that_day() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();

        List<LocalDate> sample =
                List.of(
                        LocalDate.parse("2026-04-15"), // the first known day: it sets the start
                        LocalDate.parse("2026-04-30"), // a month end
                        LocalDate.parse("2026-05-31"),
                        LocalDate.parse("2026-06-20"), // a payment day
                        LocalDate.parse("2026-06-30"), // a metal price day
                        LocalDate.parse("2026-07-03"), // a transaction day
                        LocalDate.parse("2026-07-31"),
                        LocalDate.parse("2026-08-15"), // an asset revalued
                        LocalDate.parse("2026-08-19")); // yesterday, the last cached day
        for (LocalDate day : sample) {
            NetWorthView expected = netWorthAsTheDataStoodOn(seed, day);
            Map<String, Object> cached = cachedPoint(seed.householdId(), day);

            assertThat(cached).as("a cached point on %s", day).isNotNull();
            assertThat((BigDecimal) cached.get("net_worth"))
                    .as("net worth on %s", day)
                    .isEqualByComparingTo(expected.netWorth().amount());
            assertThat((BigDecimal) cached.get("assets"))
                    .as("assets on %s", day)
                    .isEqualByComparingTo(expected.assets().amount());
            assertThat((BigDecimal) cached.get("accounts"))
                    .as("accounts on %s", day)
                    .isEqualByComparingTo(expected.accounts().amount());
            assertThat((BigDecimal) cached.get("debts"))
                    .as("debts on %s", day)
                    .isEqualByComparingTo(expected.debts().amount());
        }
        // The property is not satisfied by zeros: the sample really moves.
        assertThat(cachedPoint(seed.householdId(), sample.getFirst()).get("net_worth"))
                .isNotEqualTo(cachedPoint(seed.householdId(), sample.getLast()).get("net_worth"));
    }

    @Test
    void the_breakdown_of_a_cached_day_adds_up_to_its_totals() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        LocalDate day = LocalDate.parse("2026-07-31");

        Map<String, BigDecimal> byPart = new java.util.HashMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT part, amount FROM net_worth_point_parts"
                                + " WHERE household_id = ? AND day = ?",
                        seed.householdId(),
                        day)) {
            byPart.merge((String) row.get("part"), (BigDecimal) row.get("amount"), BigDecimal::add);
        }
        Map<String, Object> point = cachedPoint(seed.householdId(), day);

        assertThat(byPart.get("ASSET")).isEqualByComparingTo((BigDecimal) point.get("assets"));
        assertThat(byPart.get("ACCOUNT")).isEqualByComparingTo((BigDecimal) point.get("accounts"));
        assertThat(byPart.get("DEBT")).isEqualByComparingTo((BigDecimal) point.get("debts"));
    }

    // ------------------------------------------------------------------------------- recompute

    @Test
    void a_backdated_transaction_moves_later_days_and_leaves_earlier_ones_alone() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        Map<LocalDate, BigDecimal> before = netWorthByDay(seed.householdId());
        Map<LocalDate, Object> computedBefore = computedAtByDay(seed.householdId());

        // Backdated by months, after the household has been looking at the line for a while.
        createTransaction(seed.household().owner(), seed.checking(), "2026-06-10", "-200.00", null);
        List<NetWorthDirtyRepository.Dirty> marked = dirty.findAll();
        assertThat(marked).hasSize(1);
        // Rounded down to the month's first day: earlier than needed, which is always safe.
        assertThat(marked.getFirst().fromDay()).isEqualTo(LocalDate.parse("2026-06-01"));

        job.rebuildStale();
        Map<LocalDate, BigDecimal> after = netWorthByDay(seed.householdId());

        for (Map.Entry<LocalDate, BigDecimal> day : before.entrySet()) {
            if (day.getKey().isBefore(LocalDate.parse("2026-06-10"))) {
                assertThat(after.get(day.getKey()))
                        .as("%s is before the transaction", day.getKey())
                        .isEqualByComparingTo(day.getValue());
            } else {
                assertThat(after.get(day.getKey()))
                        .as("%s is on or after the transaction", day.getKey())
                        .isEqualByComparingTo(day.getValue().subtract(new BigDecimal("200.00")));
            }
        }
        // Days before the change were not even rewritten.
        Map<LocalDate, Object> computedAfter = computedAtByDay(seed.householdId());
        assertThat(computedAfter.get(LocalDate.parse("2026-05-31")))
                .isEqualTo(computedBefore.get(LocalDate.parse("2026-05-31")));
        assertThat(computedAfter.get(LocalDate.parse("2026-06-30")))
                .isNotEqualTo(computedBefore.get(LocalDate.parse("2026-06-30")));
        assertThat(dirty.findAll()).as("the mark is cleared").isEmpty();
    }

    @Test
    void a_past_value_entry_moves_the_days_it_was_in_effect_and_earlier_days_keep_the_old_value() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        Map<LocalDate, BigDecimal> before = netWorthByDay(seed.householdId());
        // The car was worth 17,200 from 1 March and 16,500 from 15 August. Say it was 15,000 from
        // 1 May: a value entered long after the fact, for a day already in the cached line.
        UUID subaru =
                jdbc.queryForObject(
                        "SELECT id FROM assets WHERE name = 'Subaru Outback'", UUID.class);

        ApiResponse added =
                seed.household()
                        .owner()
                        .post(
                                "/api/assets/" + subaru + "/value-entries",
                                "{\"value\":\"15000.00\",\"date\":\"2026-05-01\"}");

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-05-01")));
        job.rebuildStale();
        Map<LocalDate, BigDecimal> after = netWorthByDay(seed.householdId());

        for (Map.Entry<LocalDate, BigDecimal> day : before.entrySet()) {
            LocalDate date = day.getKey();
            boolean inEffect =
                    !date.isBefore(LocalDate.parse("2026-05-01"))
                            && date.isBefore(LocalDate.parse("2026-08-15"));
            BigDecimal expected =
                    inEffect ? day.getValue().subtract(new BigDecimal("2200.00")) : day.getValue();
            assertThat(after.get(date)).as("net worth on %s", date).isEqualByComparingTo(expected);
        }
        // The point of the history: 30 April still shows the old value, not today's carried back.
        assertThat(after.get(LocalDate.parse("2026-04-30")))
                .isEqualByComparingTo(before.get(LocalDate.parse("2026-04-30")));

        // Deleting the entry puts the line back.
        UUID entry =
                jdbc.queryForObject(
                        "SELECT id FROM asset_values WHERE asset_id = ? AND value_as_of = DATE"
                                + " '2026-05-01'",
                        UUID.class,
                        subaru);
        assertThat(
                        seed.household()
                                .owner()
                                .delete("/api/assets/" + subaru + "/value-entries/" + entry)
                                .status())
                .isEqualTo(204);
        job.rebuildStale();
        assertThat(netWorthByDay(seed.householdId())).isEqualTo(before);
    }

    @Test
    void deleting_a_transaction_marks_the_day_it_was_dated_on() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        UUID transaction =
                createTransaction(
                        seed.household().owner(), seed.checking(), "2026-05-11", "-10.00", null);
        job.rebuildStale();

        assertThat(seed.household().owner().delete("/api/transactions/" + transaction).status())
                .isEqualTo(204);

        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-05-01")));
    }

    @Test
    void a_failed_write_marks_nothing() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();

        ApiResponse refused =
                seed.household()
                        .owner()
                        .post(
                                "/api/transactions",
                                "{\"accountId\":\"%s\",\"date\":\"2026-06-10\",\"amount\":\"nope\"}"
                                        .formatted(seed.checking()));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(dirty.findAll()).isEmpty();
    }

    @Test
    void a_published_change_marks_with_its_transaction_and_a_rollback_marks_nothing() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        template.executeWithoutResult(
                status -> {
                    events.publishEvent(
                            new NetWorthHistoryChanged(
                                    seed.householdId(), LocalDate.parse("2026-06-05")));
                    status.setRollbackOnly();
                });
        assertThat(dirty.findAll()).as("rolled back: no mark").isEmpty();

        template.executeWithoutResult(
                status ->
                        events.publishEvent(
                                new NetWorthHistoryChanged(
                                        seed.householdId(), LocalDate.parse("2026-06-05"))));
        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-06-05")));
    }

    @Test
    void a_new_metal_price_marks_every_household_holding_that_metal_from_its_day() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        assertThat(dirty.findAll()).isEmpty();

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status ->
                                metalPrices.save(
                                        MetalPrice.of(
                                                Metal.GOLD,
                                                LocalDate.parse("2026-08-18"),
                                                new BigDecimal("2330.00"),
                                                Instant.now(),
                                                Instant.now())));
        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark -> {
                            assertThat(mark.householdId()).isEqualTo(seed.householdId());
                            assertThat(mark.fromDay()).isEqualTo(LocalDate.parse("2026-08-18"));
                        });
        job.rebuildStale();

        // A metal nobody holds marks nobody.
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status ->
                                metalPrices.save(
                                        MetalPrice.of(
                                                Metal.PLATINUM,
                                                LocalDate.parse("2026-08-18"),
                                                new BigDecimal("950.00"),
                                                Instant.now(),
                                                Instant.now())));
        assertThat(dirty.findAll()).isEmpty();
    }

    // ----------------------------------------------------------------------------- the start rule

    @Test
    void a_debt_anchored_recently_moves_the_start_and_a_paid_off_one_does_not() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiResponse first = seed.household().owner().get("/api/net-worth/history?range=all");
        assertThat(first.status()).isEqualTo(200);
        assertThat(field(first, "startsOn")).isEqualTo("2026-04-15");
        assertThat(JSON.readTree(first.body()).get("startsWith").get("name").asString())
                .isEqualTo("Vintage guitar");

        // A debt anchored after the start and paid off by its payments: it does not move it.
        UUID settled =
                debt(
                        seed.household().owner(),
                        "Old overdraft",
                        "PERSONAL_LOAN",
                        "500.00",
                        "2026-08-10",
                        "0.000",
                        "50.00");
        payment(seed.household().owner(), settled, LocalDate.of(2026, 8, 18), "500.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT paid_off_at IS NOT NULL FROM debts WHERE id = ?",
                                Boolean.class,
                                settled))
                .isTrue();
        job.rebuildStale();
        ApiResponse afterPaidOff = seed.household().owner().get("/api/net-worth/history?range=all");
        assertThat(field(afterPaidOff, "startsOn")).isEqualTo("2026-04-15");

        // It counted on the days it was owed: the line rises by exactly 500 on the day it was paid.
        Map<LocalDate, BigDecimal> line = netWorthByDay(seed.householdId());
        assertThat(
                        line.get(LocalDate.parse("2026-08-18"))
                                .subtract(line.get(LocalDate.parse("2026-08-17"))))
                .isEqualByComparingTo("500.00");
        assertThat(
                        line.get(LocalDate.parse("2026-08-10"))
                                .subtract(line.get(LocalDate.parse("2026-08-09"))))
                .as("owed from its anchor day: 500 on the debt, less the day's own transaction")
                .isEqualByComparingTo("-575.10");

        // A debt anchored last month, and unpaid: it moves the start to its anchor.
        debt(
                seed.household().owner(),
                "Dental plan",
                "MEDICAL",
                "1200.00",
                "2026-07-20",
                "5.000",
                "50.00");
        job.rebuildStale();
        ApiResponse moved = seed.household().owner().get("/api/net-worth/history?range=1y");

        assertThat(field(moved, "startsOn")).isEqualTo("2026-07-20");
        assertThat(JSON.readTree(moved.body()).get("startsWith").get("part").asString())
                .isEqualTo("DEBT");
        assertThat(JSON.readTree(moved.body()).get("startsWith").get("name").asString())
                .isEqualTo("Dental plan");
        JsonNode points = JSON.readTree(moved.body()).get("points");
        assertThat(points.get(0).get("day").asString())
                .as("nothing before the start, not zero")
                .isEqualTo("2026-07-20");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM net_worth_points WHERE day < DATE '2026-07-20'",
                                Long.class))
                .isZero();
    }

    // ------------------------------------------------------------------------------- isolation

    @Test
    void rebuilding_one_household_never_reads_or_writes_another() {
        Seed seed = seedTheDemoHousehold();
        UUID theirs = seedAnotherHousehold();
        // Their sentinel row: if a rebuild of ours touched theirs it would be deleted or replaced.
        jdbc.update(
                "INSERT INTO net_worth_points (household_id, day, net_worth, assets, accounts, debts,"
                        + " computed_at) VALUES (?, DATE '2026-05-01', 1.2300, 0, 1.2300, 0,"
                        + " TIMESTAMPTZ '2020-01-01 00:00:00+00')",
                theirs);
        dirty.mark(seed.householdId(), null);
        jdbc.update("DELETE FROM net_worth_dirty WHERE household_id = ?", theirs);

        job.rebuildStale();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT net_worth FROM net_worth_points WHERE household_id = ?",
                                BigDecimal.class,
                                theirs))
                .isEqualByComparingTo("1.23");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM net_worth_points WHERE household_id = ?",
                                Long.class,
                                seed.householdId()))
                .isGreaterThan(100L);

        // And the other way round: theirs is rebuilt from their own data, and ours is not touched.
        Map<LocalDate, Object> computed = computedAtByDay(seed.householdId());
        dirty.mark(theirs, null);

        job.rebuildStale();

        assertThat(computedAtByDay(seed.householdId())).isEqualTo(computed);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT net_worth FROM net_worth_points WHERE household_id = ?"
                                        + " AND day = DATE '2026-08-19'",
                                BigDecimal.class,
                                theirs))
                .isEqualByComparingTo("98765.4321");
    }

    @Test
    void the_endpoint_returns_only_the_callers_household() {
        Seed seed = seedTheDemoHousehold();
        UUID theirs = seedAnotherHousehold();
        dirty.mark(theirs, null);
        job.rebuildStale();

        ApiResponse mine = seed.household().owner().get("/api/net-worth/history?range=1y");

        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.body()).doesNotContain("98765").doesNotContain("Elsewhere");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM net_worth_points WHERE household_id = ?",
                                Long.class,
                                theirs))
                .isGreaterThan(0L);
    }

    // --------------------------------------------------------------------------------- endpoint

    @Test
    void a_viewer_may_read_the_history_on_both_transports() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();

        ApiResponse web = seed.household().viewer().get("/api/net-worth/history");
        ApiResponse bearer = seed.viewerPhone().get("/api/net-worth/history");

        assertThat(web.status()).isEqualTo(200);
        assertThat(bearer.status()).isEqualTo(200);
        assertThat(bearer.body()).isEqualTo(web.body());
        assertThat(anonymous().get("/api/net-worth/history").status()).isEqualTo(401);
    }

    @Test
    void the_default_range_is_a_year_and_other_values_are_refused() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiClient owner = seed.household().owner();

        assertThat(owner.get("/api/net-worth/history").body())
                .isEqualTo(owner.get("/api/net-worth/history?range=1y").body());
        for (String bad : List.of("2y", "ALL", "3M", "all%20", "1y;DROP", "-1", "0")) {
            ApiResponse refused = owner.get("/api/net-worth/history?range=" + bad);
            assertThat(refused.status()).as("range=%s", bad).isEqualTo(400);
            assertThat(refused.stringField("code")).isEqualTo("validation-failed");
            assertThat(refused.body()).contains("\"field\":\"range\"");
        }
        assertThat(owner.get("/api/net-worth/history?range=3m").status()).isEqualTo(200);
        assertThat(owner.get("/api/net-worth/history?range=all").status()).isEqualTo(200);
    }

    @Test
    void three_months_and_a_year_return_every_day_and_all_returns_month_ends_and_today()
            throws Exception {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiClient owner = seed.household().owner();

        List<String> threeMonths = days(owner.get("/api/net-worth/history?range=3m"));
        List<String> year = days(owner.get("/api/net-worth/history?range=1y"));
        List<String> all = days(owner.get("/api/net-worth/history?range=all"));

        // 2026-05-20 to 2026-08-19 cached, then today.
        assertThat(threeMonths.getFirst()).isEqualTo("2026-05-20");
        assertThat(threeMonths).hasSize(92 + 1);
        assertThat(threeMonths.getLast()).isEqualTo("2026-08-20");
        // From the start, 2026-04-15, every day.
        assertThat(year.getFirst()).isEqualTo("2026-04-15");
        assertThat(year).hasSize(127 + 1);
        assertThat(all)
                .containsExactly(
                        "2026-04-30",
                        "2026-05-31",
                        "2026-06-30",
                        "2026-07-31",
                        "2026-08-19",
                        "2026-08-20");
    }

    @Test
    void today_is_computed_live_and_agrees_with_net_worth_and_only_the_last_point_has_parts()
            throws Exception {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiClient owner = seed.household().owner();
        // Cached today would be stale by now: write a row for today that a live read must ignore.
        jdbc.update(
                "INSERT INTO net_worth_points (household_id, day, net_worth, assets, accounts, debts)"
                        + " VALUES (?, DATE '2026-08-20', 1, 1, 1, 1)",
                seed.householdId());

        JsonNode history = JSON.readTree(owner.get("/api/net-worth/history?range=3m").body());
        JsonNode live = JSON.readTree(owner.get("/api/net-worth").body());
        JsonNode last = history.get("points").get(history.get("points").size() - 1);

        assertThat(last.get("day").asString()).isEqualTo("2026-08-20");
        assertThat(new BigDecimal(last.get("netWorth").asString()))
                .isEqualByComparingTo(new BigDecimal(live.get("netWorth").asString()));
        assertThat(new BigDecimal(last.get("assets").asString()))
                .isEqualByComparingTo(new BigDecimal(live.get("assets").asString()));
        assertThat(new BigDecimal(last.get("accounts").asString()))
                .isEqualByComparingTo(new BigDecimal(live.get("accounts").asString()));
        assertThat(new BigDecimal(last.get("debts").asString()))
                .isEqualByComparingTo(new BigDecimal(live.get("debts").asString()));
        assertThat(history.get("currency").asString()).isEqualTo("USD");
        // Amounts are strings (ADR-0006), parts only on the response, not on each point.
        assertThat(last.get("netWorth").isString()).isTrue();
        assertThat(history.get("points").get(0).has("parts")).isFalse();
        assertThat(history.get("parts").size()).isGreaterThan(3);
        BigDecimal debtParts = BigDecimal.ZERO;
        for (JsonNode part : history.get("parts")) {
            if ("DEBT".equals(part.get("part").asString())) {
                debtParts = debtParts.add(new BigDecimal(part.get("amount").asString()));
            }
        }
        assertThat(debtParts).isEqualByComparingTo(new BigDecimal(last.get("debts").asString()));
    }

    @Test
    void a_new_household_with_nothing_held_gets_today_alone() throws Exception {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        job.rebuildStale();

        JsonNode history = JSON.readTree(owner.get("/api/net-worth/history").body());

        assertThat(history.path("startsOn").isNull() || history.path("startsOn").isMissingNode())
                .isTrue();
        assertThat(
                        history.path("startsWith").isNull()
                                || history.path("startsWith").isMissingNode())
                .isTrue();
        assertThat(history.get("points")).hasSize(1);
    }

    // ------------------------------------------------------------------------ bounded rebuilds

    @Test
    void a_transaction_dated_before_1900_is_refused_on_create_and_update() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        UUID account = account(owner, "Old", "CHECKING", "GBP", "100.00");
        UUID fine = createTransaction(owner, account, "1900-01-01", "-1.00", null);

        ApiResponse created =
                owner.post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"0001-01-01\",\"amount\":\"-1.00\"}"
                                .formatted(account));
        long version =
                JSON.readTree(owner.get("/api/transactions/" + fine).body())
                        .get("version")
                        .asLong();
        ApiResponse updated =
                owner.patch(
                        "/api/transactions/" + fine,
                        "{\"date\":\"0001-01-01\",\"version\":" + version + "}");

        assertThat(created.status()).isEqualTo(400);
        assertThat(created.stringField("code")).isEqualTo("validation-failed");
        assertThat(created.body()).contains("\"field\":\"date\"");
        assertThat(updated.status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(1L);
    }

    @Test
    void a_household_whose_data_reaches_back_to_1900_rebuilds_in_bounded_time() {
        createFirstUser();
        ApiClient owner = signIn(OWNER_EMAIL, OWNER_SECRET);
        UUID account = account(owner, "Old", "CHECKING", "GBP", "100.00");
        createTransaction(owner, account, "1900-01-01", "50.00", null);
        debt(owner, "Old loan", "PERSONAL_LOAN", "300.00", "1900-01-01", "5.000", "20.00");
        UUID household = jdbc.queryForObject("SELECT id FROM households", UUID.class);

        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                java.time.Duration.ofMinutes(3), () -> job.rebuildStale());

        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        long days =
                java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(1900, 1, 1), yesterday) + 1;
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM net_worth_points WHERE household_id = ?",
                                Long.class,
                                household))
                .isEqualTo(days);
        assertThat(dirty.findAll()).isEmpty();
        ApiResponse all = owner.get("/api/net-worth/history?range=all");
        assertThat(field(all, "startsOn")).isEqualTo("1900-01-01");
        assertThat(days(all).size()).as("month ends, not every day").isLessThan(1600);
    }

    // ------------------------------------------------------------------- the anchor in force

    @Test
    void
            a_balance_confirmed_for_an_earlier_date_than_a_guess_replaces_the_guess_from_its_own_date() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        ApiClient owner = seed.household().owner();
        Map<LocalDate, BigDecimal> debtsBefore = debtsByDay(seed.householdId());
        BigDecimal liveBefore = liveDebts(owner);

        // A guess dated the 15th, then the statement for the 31st of the month before.
        UUID guess =
                debt(owner, "Guess", "PERSONAL_LOAN", "1000.00", "2026-08-15", "0.000", "50.00");
        ApiResponse confirmed =
                owner.post(
                        "/api/debts/" + guess + "/balance",
                        "{\"balance\":\"800.00\",\"balanceDate\":\"2026-07-31\"}");
        assertThat(confirmed.status()).isEqualTo(200);
        job.rebuildStale();

        // Yesterday's cached balance follows the new anchor, and agrees with today's live figure,
        // because nothing happened between them.
        Map<LocalDate, BigDecimal> debtsAfter = debtsByDay(seed.householdId());
        for (String day :
                List.of("2026-08-01", "2026-08-10", "2026-08-14", "2026-08-15", "2026-08-19")) {
            LocalDate date = LocalDate.parse(day);
            assertThat(debtsAfter.get(date).subtract(debtsBefore.get(date)))
                    .as("the 800 statement is in force on %s, not the 1000 guess", day)
                    .isEqualByComparingTo("800.00");
        }
        assertThat(liveDebts(owner).subtract(liveBefore)).isEqualByComparingTo("800.00");
        // First known on the statement's date, and nothing is shown before it.
        assertThat(field(owner.get("/api/net-worth/history?range=all"), "startsOn"))
                .isEqualTo("2026-07-31");
    }

    private Map<LocalDate, BigDecimal> debtsByDay(UUID householdId) {
        Map<LocalDate, BigDecimal> byDay = new java.util.TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, debts FROM net_worth_points WHERE household_id = ?",
                        householdId)) {
            byDay.put(
                    ((java.sql.Date) row.get("day")).toLocalDate(), (BigDecimal) row.get("debts"));
        }
        return byDay;
    }

    private BigDecimal liveDebts(ApiClient owner) {
        return new BigDecimal(
                JSON.readTree(owner.get("/api/net-worth").body()).get("debts").asString());
    }

    // ------------------------------------------------------------- what counts today is held

    @Test
    void a_metal_with_no_price_is_worth_nothing_today_and_does_not_stop_the_history() {
        Seed seed = seedTheDemoHousehold();
        asset(
                seed.household().owner(),
                """
                {"name":"Silver bars","kind":"PRECIOUS_METAL","valuation":"LIVE_PRICE",
                 "metal":"SILVER","quantity":"20","unit":"TROY_OUNCE","purity":"0.999"}
                """);
        job.rebuildStale();

        ApiResponse all = seed.household().owner().get("/api/net-worth/history?range=all");

        assertThat(field(all, "startsOn")).isEqualTo("2026-04-15");
        assertThat(days(all).size()).isGreaterThan(3);
    }

    // ----------------------------------------------------------------- nested transactions

    @Test
    void a_nested_transaction_keeps_its_own_marks_and_the_outer_keeps_its_own() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        TransactionTemplate inner = new TransactionTemplate(transactionManager);
        inner.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        outer.executeWithoutResult(
                status -> {
                    insertTransaction(seed, "2026-03-05");
                    inner.executeWithoutResult(status2 -> insertTransaction(seed, "2026-06-10"));
                    // The inner one committed and marked from its own day, not the outer's.
                    assertThat(dirty.findAll())
                            .singleElement()
                            .satisfies(
                                    mark ->
                                            assertThat(mark.fromDay())
                                                    .isEqualTo(LocalDate.parse("2026-06-01")));
                    status.setRollbackOnly();
                });

        assertThat(dirty.findAll())
                .as("the outer rolled back, and its mark with it")
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-06-01")));
    }

    // ------------------------------------------------------------------- when the mark is taken

    private void insertTransaction(Seed seed, String date) {
        var account =
                accountRepository
                        .findByIdAndHouseholdId(seed.checking(), seed.householdId())
                        .orElseThrow();
        transactionRepository.saveAndFlush(
                Transaction.of(
                        account,
                        LocalDate.parse(date),
                        Money.of(new BigDecimal("-1.00"), java.util.Currency.getInstance("USD")),
                        TransactionStatus.CLEARED));
    }

    @Test
    void writers_taking_a_debt_row_and_a_transaction_in_opposite_orders_do_not_deadlock()
            throws Exception {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        UUID visa = jdbc.queryForObject("SELECT id FROM debts WHERE name = 'Visa'", UUID.class);
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        CountDownLatch firstHoldsTheDebt = new CountDownLatch(1);
        CountDownLatch secondHasWritten = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // First: the debt row, then a transaction. Second: the transaction, then the debt row.
            Future<?> first =
                    pool.submit(
                            () ->
                                    template.executeWithoutResult(
                                            status -> {
                                                takeTheDebtRow(visa);
                                                firstHoldsTheDebt.countDown();
                                                await(secondHasWritten);
                                                pause(500);
                                                insertTransaction(seed, "2026-06-10");
                                            }));
            Future<?> second =
                    pool.submit(
                            () -> {
                                await(firstHoldsTheDebt);
                                template.executeWithoutResult(
                                        status -> {
                                            insertTransaction(seed, "2026-05-10");
                                            secondHasWritten.countDown();
                                            takeTheDebtRow(visa);
                                        });
                            });

            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE amount = -1.00",
                                Long.class))
                .isEqualTo(2L);
        // Both marked, coalesced: one row, from the earlier of their days.
        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-05-01")));
    }

    @Test
    void a_long_write_does_not_hold_the_dirty_row_against_another_writer_before_it_commits()
            throws Exception {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        CountDownLatch written = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> longWrite =
                    pool.submit(
                            () ->
                                    template.executeWithoutResult(
                                            status -> {
                                                insertTransaction(seed, "2026-05-11");
                                                written.countDown();
                                                await(release);
                                            }));
            await(written);

            // Another writer in the same household commits while the first is still open.
            Future<UUID> other =
                    pool.submit(
                            () ->
                                    createTransaction(
                                            seed.household().owner(),
                                            seed.checking(),
                                            "2026-06-12",
                                            "-2.00",
                                            null));
            assertThat(other.get(15, TimeUnit.SECONDS)).isNotNull();
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM net_worth_dirty WHERE marked_at IS NOT NULL",
                                    Long.class))
                    .as("the other writer's own mark, and the open write has taken none yet")
                    .isEqualTo(1L);
            assertThat(dirty.findAll().getFirst().fromDay())
                    .isEqualTo(LocalDate.parse("2026-06-01"));

            release.countDown();
            longWrite.get(15, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(dirty.findAll().getFirst().fromDay()).isEqualTo(LocalDate.parse("2026-05-01"));
    }

    /** Locks the debt's row for the rest of the transaction, as any write to it does. */
    private void takeTheDebtRow(UUID debt) {
        jdbc.update("UPDATE debts SET updated_at = clock_timestamp() WHERE id = ?", debt);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("timed out waiting for the other writer");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------------- kept anchors

    @Test
    void confirming_a_balance_later_does_not_move_the_start_or_change_earlier_days() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        Map<LocalDate, BigDecimal> before = netWorthByDay(seed.householdId());
        String startBefore =
                field(seed.household().owner().get("/api/net-worth/history?range=all"), "startsOn");
        UUID visa = jdbc.queryForObject("SELECT id FROM debts WHERE name = 'Visa'", UUID.class);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_anchors WHERE debt_id = ?",
                                Long.class,
                                visa))
                .as("the anchor it was created with")
                .isEqualTo(1L);

        ApiResponse confirmed =
                seed.household()
                        .owner()
                        .post(
                                "/api/debts/" + visa + "/balance",
                                "{\"balance\":\"6180.00\",\"balanceDate\":\"2026-08-20\"}");
        assertThat(confirmed.status()).isEqualTo(200);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_anchors WHERE debt_id = ?",
                                Long.class,
                                visa))
                .as("the new anchor is kept beside the old")
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                        "SELECT anchor_date FROM debts WHERE id = ?",
                                        java.sql.Date.class,
                                        visa)
                                .toLocalDate())
                .as("the debts table still holds today's anchor")
                .isEqualTo(LocalDate.parse("2026-08-20"));
        job.rebuildStale();

        Map<LocalDate, BigDecimal> after = netWorthByDay(seed.householdId());
        assertThat(
                        field(
                                seed.household().owner().get("/api/net-worth/history?range=all"),
                                "startsOn"))
                .isEqualTo(startBefore)
                .isEqualTo("2026-04-15");
        for (Map.Entry<LocalDate, BigDecimal> day : before.entrySet()) {
            assertThat(after.get(day.getKey()))
                    .as("%s, before the confirmation, is unchanged", day.getKey())
                    .isEqualByComparingTo(day.getValue());
        }
    }

    // ------------------------------------------------------------------------------- the marks

    @Test
    void marks_keep_the_earliest_day_and_everything_beats_any_day() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();

        dirty.mark(seed.householdId(), LocalDate.parse("2026-06-01"));
        dirty.mark(seed.householdId(), LocalDate.parse("2026-07-01"));
        assertThat(dirty.findAll().getFirst().fromDay()).isEqualTo(LocalDate.parse("2026-06-01"));
        dirty.mark(seed.householdId(), LocalDate.parse("2026-05-01"));
        assertThat(dirty.findAll().getFirst().fromDay()).isEqualTo(LocalDate.parse("2026-05-01"));
        dirty.mark(seed.householdId(), null);
        assertThat(dirty.findAll().getFirst().fromDay()).isNull();
        dirty.mark(seed.householdId(), LocalDate.parse("2026-08-01"));
        assertThat(dirty.findAll().getFirst().fromDay()).as("null wins").isNull();
    }

    @Test
    void a_mark_that_moved_while_a_household_was_rebuilt_is_not_cleared() {
        Seed seed = seedTheDemoHousehold();
        job.rebuildStale();
        dirty.mark(seed.householdId(), LocalDate.parse("2026-06-01"));
        NetWorthDirtyRepository.Dirty read = dirty.findAll().getFirst();

        // A newer change arrives after the job read the row.
        dirty.mark(seed.householdId(), LocalDate.parse("2026-07-01"));

        assertThat(dirty.clear(seed.householdId(), read.markedAt())).isFalse();
        NetWorthDirtyRepository.Dirty now = dirty.findAll().getFirst();
        assertThat(now.markedAt()).isAfter(read.markedAt());
        assertThat(now.fromDay()).isEqualTo(LocalDate.parse("2026-06-01"));
        assertThat(dirty.clear(seed.householdId(), now.markedAt())).isTrue();
        assertThat(dirty.findAll()).isEmpty();
    }

    @Test
    void the_nightly_safety_net_rebuilds_everything_once_a_day() {
        Seed seed = seedTheDemoHousehold();
        job.runDueWork();
        Map<LocalDate, Object> computed = computedAtByDay(seed.householdId());
        assertThat(dirty.findAll()).isEmpty();

        job.runDueWork();
        assertThat(computedAtByDay(seed.householdId()))
                .as("the same day: nothing was marked, nothing rebuilt")
                .isEqualTo(computed);

        clock.moveTo(DEMO_TODAY.plusSeconds(24 * 3600));
        job.runDueWork();

        assertThat(computedAtByDay(seed.householdId()))
                .as("a new day: every household was rebuilt, and one more day is cached")
                .isNotEqualTo(computed)
                .containsKey(LocalDate.parse("2026-08-20"));
    }

    // ------------------------------------------------------------------------------- helpers

    private record Seed(
            Household household,
            UUID householdId,
            UUID ownerUserId,
            UUID checking,
            ApiClient viewerPhone) {}

    private Seed seedTheDemoHousehold() {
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

        // Issued at real time, like the invitations: a token's expiry is written from the clock.
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        clock.moveTo(DEMO_TODAY);
        UUID checking = account(owner, "Everyday Checking", "CHECKING", "USD", "2000.00");
        UUID savings = account(owner, "Emergency Fund", "SAVINGS", "USD", "5000.00");
        UUID card = account(owner, "Travel Card", "CREDIT_CARD", "USD", "-300.00");
        UUID berlin = account(owner, "Berlin Savings", "SAVINGS", "EUR", "1200.00");
        for (String[] row :
                new String[][] {
                    {"2026-02-10", "3000.00"}, {"2026-03-01", "-800.00"},
                    {"2026-03-10", "-150.25"}, {"2026-04-05", "3000.00"},
                    {"2026-05-02", "-1200.50"}, {"2026-06-15", "3000.00"},
                    {"2026-07-03", "-2100.00"}, {"2026-08-10", "-75.10"}
                }) {
            createTransaction(owner, checking, row[0], row[1], null);
        }
        createTransaction(owner, savings, "2026-03-20", "500.00", null);
        createTransaction(owner, savings, "2026-06-20", "500.00", null);
        createTransaction(owner, card, "2026-05-12", "-220.40", null);
        createTransaction(owner, card, "2026-07-22", "-88.88", null);
        createTransaction(owner, berlin, "2026-04-01", "100.00", null);

        UUID visa = debt(owner, "Visa", "CREDIT_CARD", "8240.00", "2026-02-20", "22.900", "185.00");
        for (int month = 3; month <= 8; month++) {
            payment(owner, visa, LocalDate.of(2026, month, 20), "445.00");
        }
        UUID car = debt(owner, "Car loan", "CAR_LOAN", "10650.00", "2026-03-01", "6.400", "342.00");
        payment(owner, car, LocalDate.of(2026, 4, 5), "342.00");
        payment(owner, car, LocalDate.of(2026, 6, 5), "342.00");
        debt(owner, "Student loan", "STUDENT_LOAN", "9650.00", "2026-04-01", "4.500", "118.00");

        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");
        String[][] prices = {
            {"GOLD", "2026-02-28", "2200.00"}, {"GOLD", "2026-03-31", "2250.00"},
            {"GOLD", "2026-04-30", "2280.00"}, {"GOLD", "2026-05-31", "2290.00"},
            {"GOLD", "2026-06-30", "2302.40"}, {"GOLD", "2026-07-31", "2318.75"},
            {"GOLD", "2026-08-20", "2341.10"}
        };
        for (String[] price : prices) {
            jdbc.update(
                    "INSERT INTO metal_prices (metal, price_day, price, currency, taken_at,"
                            + " fetched_at) VALUES (?, ?::date, ?::numeric, 'USD',"
                            + " ?::date::timestamptz, ?::date::timestamptz)",
                    price[0],
                    price[1],
                    price[2],
                    price[1],
                    price[1]);
        }
        UUID subaru =
                asset(
                        owner,
                        """
                        {"name":"Subaru Outback","kind":"VEHICLE","valuation":"MANUAL",
                         "value":"17200.00","valueAsOf":"2026-03-01"}
                        """);
        long version =
                JSON.readTree(owner.get("/api/assets/" + subaru).body()).get("version").asLong();
        assertThat(
                        owner.patch(
                                        "/api/assets/" + subaru,
                                        "{\"value\":\"16500.00\",\"valueAsOf\":\"2026-08-15\","
                                                + "\"version\":"
                                                + version
                                                + "}")
                                .status())
                .isEqualTo(200);
        asset(
                owner,
                """
                {"name":"Gold sovereigns","kind":"PRECIOUS_METAL","valuation":"LIVE_PRICE",
                 "metal":"GOLD","quantity":"79.880000","unit":"GRAM","purity":"0.9167"}
                """);
        asset(
                owner,
                """
                {"name":"Vintage guitar","kind":"OTHER","valuation":"MANUAL",
                 "value":"4200.00","valueAsOf":"2026-04-15"}
                """);

        // Accounts and assets are stamped with the JVM's clock, which is real time (docs/memory/
        // gotchas.md: Hibernate's @CreationTimestamp ignores the Clock), so they are moved to the
        // demo household's past: it was set up at the start of the year.
        jdbc.update("UPDATE accounts SET created_at = TIMESTAMPTZ '2026-01-01 09:00:00+00'");
        jdbc.update("UPDATE assets SET created_at = TIMESTAMPTZ '2026-01-01 09:00:00+00'");

        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        return new Seed(household, householdId, userIdOf(OWNER_EMAIL), checking, viewerPhone);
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

    private UUID asset(ApiClient owner, String body) {
        ApiResponse created = owner.post("/api/assets", body);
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

    /**
     * What {@code /api/net-worth} says if today is {@code day} and the data stops there: the rows
     * dated after it removed, inside a transaction that is rolled back. The data cannot be asked
     * "as of" any other way, because today's net worth sums every transaction there is.
     */
    private NetWorthView netWorthAsTheDataStoodOn(Seed seed, LocalDate day) {
        clock.moveTo(day.atTime(12, 0).toInstant(ZoneOffset.UTC));
        try {
            return new TransactionTemplate(transactionManager)
                    .execute(
                            status -> {
                                jdbc.update("DELETE FROM transactions WHERE date > ?", day);
                                jdbc.update("DELETE FROM debt_payments WHERE paid_date > ?", day);
                                jdbc.update("DELETE FROM asset_values WHERE value_as_of > ?", day);
                                jdbc.update("DELETE FROM metal_prices WHERE price_day > ?", day);
                                NetWorthView view = netWorth.netWorth(seed.ownerUserId());
                                status.setRollbackOnly();
                                return view;
                            });
        } finally {
            clock.moveTo(DEMO_TODAY);
        }
    }

    private Map<String, Object> cachedPoint(UUID householdId, LocalDate day) {
        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        "SELECT net_worth, assets, accounts, debts FROM net_worth_points"
                                + " WHERE household_id = ? AND day = ?",
                        householdId,
                        day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Map<LocalDate, BigDecimal> netWorthByDay(UUID householdId) {
        Map<LocalDate, BigDecimal> byDay = new java.util.TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, net_worth FROM net_worth_points WHERE household_id = ?",
                        householdId)) {
            byDay.put(
                    ((java.sql.Date) row.get("day")).toLocalDate(),
                    (BigDecimal) row.get("net_worth"));
        }
        return byDay;
    }

    private Map<LocalDate, Object> computedAtByDay(UUID householdId) {
        Map<LocalDate, Object> byDay = new java.util.TreeMap<>();
        for (Map<String, Object> row :
                jdbc.queryForList(
                        "SELECT day, computed_at FROM net_worth_points WHERE household_id = ?",
                        householdId)) {
            byDay.put(((java.sql.Date) row.get("day")).toLocalDate(), row.get("computed_at"));
        }
        return byDay;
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
     * do.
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
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance, created_at) VALUES (?, ?, 'Their"
                                            + " savings', 'SAVINGS', 'USD', 98765.4321, TIMESTAMPTZ"
                                            + " '2026-01-01 09:00:00+00')",
                                    UUID.randomUUID(),
                                    household);
                        });
        return household;
    }
}
