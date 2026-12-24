package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Planned extra payments (ADR-0057, docs/features/debt-plan.md, "Planned extra payments and Pay
 * extra", #68) end to end against a real PostgreSQL: the December example, the current month, the
 * overflow, <em>Let the plan decide</em>, the budget, the link rules and the concurrency of them,
 * archived and deleted rows, and the roles on both credential transports.
 *
 * <p>The household's clock is movable and shares {@code DebtPlanHistoryIT}'s Spring context: it is
 * seeded at real time and then lives on {@link #DEMO_TODAY}, so "December" is always the future of
 * the household's calendar whatever day the suite runs on.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
class PlannedExtrasIT extends ApiTestBase {

    private static final Instant DEMO_TODAY = Instant.parse("2026-08-20T12:00:00Z");
    private static final String TODAY = "2026-08-20";
    private static final String BASE = "/api/debt-plan/planned-extras";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private DemoFixtureIT.SettableClock clock;
    @Autowired private com.budgetowl.networth.service.NetWorthHistoryJob job;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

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

    // ------------------------------------------------------------------ the December example

    @Test
    void two_thousand_in_december_moves_december_and_the_dates_and_no_other_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode planBefore = json(owner.get("/api/debt-plan"));
        Map<String, JsonNode> visaBefore = months(owner, seed.visa());
        Map<String, String> budgetBefore = budgets(owner, "2026-09", "2026-11", "2027-01");
        JsonNode decemberBefore = json(owner.get("/api/periods/2026-12/summary"));

        ApiResponse created = plan(owner, null, "2026-12", "2000.00", null);

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        JsonNode row = json(created);
        assertThat(row.get("amount").asString()).isEqualTo("2000.0000");
        assertThat(row.get("paid").asString()).isEqualTo("0.0000");
        assertThat(row.get("remaining").asString()).isEqualTo("2000.0000");
        assertThat(row.get("debtId").isNull()).as("Let the plan decide").isTrue();
        assertThat(row.get("target").get("debtId").asString())
                .as("avalanche pays the dearest rate, derived and not stored")
                .isEqualTo(seed.visa().toString());
        assertThat(created.header("Location")).isPresent();

        // The plan: the dates and the interest move, the other months of the schedule do not.
        JsonNode planAfter = json(owner.get("/api/debt-plan"));
        JsonNode before = planBefore.get("currencies").get(0).get("selected");
        JsonNode after = planAfter.get("currencies").get(0).get("selected");
        assertThat(after.get("debtFreeMonth").asString())
                .isLessThanOrEqualTo(before.get("debtFreeMonth").asString());
        assertThat(decimal(after.get("totalInterest")))
                .isLessThan(decimal(before.get("totalInterest")));
        assertThat(rung(after, "Visa").get("payoffMonth").asString())
                .isLessThan(rung(before, "Visa").get("payoffMonth").asString());
        assertThat(planAfter.get("monthlyAmount")).isEqualTo(planBefore.get("monthlyAmount"));
        assertThat(rung(after, "Visa").get("extra"))
                .as("the plan's standing extra is the regular one, not December's")
                .isEqualTo(rung(before, "Visa").get("extra"));

        Map<String, JsonNode> visaAfter = months(owner, seed.visa());
        for (String month : visaBefore.keySet()) {
            if (month.compareTo("2026-12") < 0) {
                assertThat(visaAfter.get(month))
                        .as("%s is before December and does not move", month)
                        .isEqualTo(visaBefore.get(month));
            }
        }
        JsonNode december = visaAfter.get("2026-12");
        assertThat(decimal(december.get("paid")))
                .isEqualByComparingTo(
                        decimal(visaBefore.get("2026-12").get("paid"))
                                .add(new BigDecimal("2000.00")));
        assertThat(december.get("plannedExtra").asString()).isEqualTo("2000.0000");
        assertThat(visaBefore.get("2026-12").get("plannedExtra").isNull()).isTrue();

        // The upcoming list on the plan page.
        JsonNode upcoming = planAfter.get("plannedExtras");
        assertThat(upcoming).hasSize(1);
        assertThat(upcoming.get(0).get("month").asString()).isEqualTo("2026-12");
        assertThat(upcoming.get(0).get("notNeeded").asBoolean()).isFalse();

        // The budget: only December moves, by exactly the planned extra, in three places.
        assertThat(budgets(owner, "2026-09", "2026-11", "2027-01"))
                .as("every other month is identical to the cent")
                .isEqualTo(budgetBefore);
        JsonNode decemberAfter = json(owner.get("/api/periods/2026-12/summary"));
        assertThat(decimal(decemberAfter.get("left")))
                .isEqualByComparingTo(
                        decimal(decemberBefore.get("left")).subtract(new BigDecimal("2000")));
        assertThat(decimal(decemberAfter.get("committed")))
                .isEqualByComparingTo(
                        decimal(decemberBefore.get("committed")).add(new BigDecimal("2000")));
        assertThat(decimal(decemberAfter.get("debtPayments")))
                .isEqualByComparingTo(
                        decimal(decemberBefore.get("debtPayments")).add(new BigDecimal("2000")));
        JsonNode rows = decemberAfter.get("breakdown").get("debtPayments").get("plannedExtras");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("id").asString()).isEqualTo(row.get("id").asString());
        assertThat(rows.get(0).get("amount").asString()).isEqualTo("2000.0000");
        assertThat(rows.get(0).get("counted").asString()).isEqualTo("2000.0000");
        assertThat(rows.get(0).get("target").get("debtId").asString())
                .isEqualTo(seed.visa().toString());
        assertThat(decemberBefore.get("breakdown").get("debtPayments").get("plannedExtras"))
                .isEmpty();
    }

    @Test
    void a_debts_row_is_added_to_that_debt_and_the_others_keep_their_schedule() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        Map<String, JsonNode> visaBefore = months(owner, seed.visa());
        Map<String, JsonNode> carBefore = months(owner, seed.car());

        ApiResponse created = plan(owner, seed.car(), "2026-12", "1500.00", "Bonus");

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(json(created).get("debtName").asString()).isEqualTo("Car loan");
        assertThat(json(created).get("target").get("debtId").asString())
                .isEqualTo(seed.car().toString());
        Map<String, JsonNode> carAfter = months(owner, seed.car());
        assertThat(carAfter.get("2026-12").get("plannedExtra").asString()).isEqualTo("1500.0000");
        assertThat(decimal(carAfter.get("2026-12").get("paid")))
                .isEqualByComparingTo(
                        decimal(carBefore.get("2026-12").get("paid")).add(new BigDecimal("1500")));
        assertThat(months(owner, seed.visa()).get("2026-12"))
                .as("the Visa is untouched in December")
                .isEqualTo(visaBefore.get("2026-12"));
    }

    @Test
    void several_rows_in_one_month_add_up_in_the_plan_and_the_budget_lists_each() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode before = json(owner.get("/api/periods/2026-12/summary"));

        plan(owner, null, "2026-12", "300.00", null);
        plan(owner, null, "2026-12", "200.00", null);
        plan(owner, seed.car(), "2026-12", "100.00", null);

        JsonNode after = json(owner.get("/api/periods/2026-12/summary"));
        assertThat(after.get("breakdown").get("debtPayments").get("plannedExtras")).hasSize(3);
        assertThat(decimal(after.get("left")))
                .isEqualByComparingTo(decimal(before.get("left")).subtract(new BigDecimal("600")));
        assertThat(months(owner, seed.visa()).get("2026-12").get("plannedExtra").asString())
                .isEqualTo("500.0000");
    }

    // ------------------------------------------------------------------------- the current month

    @Test
    void a_partly_paid_current_month_counts_what_is_left_and_the_payment_is_not_counted_twice() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra =
                UUID.fromString(plan(owner, null, "2026-08", "2000.00", null).stringField("id"));
        assertThat(augustTotal(owner, seed))
                .as("minimums, extra and all of the row")
                .isEqualByComparingTo("2905.00");

        ApiResponse paid =
                pay(
                        owner,
                        seed.visa(),
                        TODAY,
                        "1500.00",
                        "\"plannedExtraId\":\"" + extra + "\",\"plannedExtraPart\":\"1500.00\"");

        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        JsonNode payment = json(paid);
        assertThat(payment.get("plannedExtraId").asString()).isEqualTo(extra.toString());
        assertThat(payment.get("plannedExtraPart").asString()).isEqualTo("1500.0000");
        JsonNode row = row(owner, extra);
        assertThat(row.get("paid").asString()).isEqualTo("1500.0000");
        assertThat(row.get("remaining").asString()).isEqualTo("500.0000");
        assertThat(augustTotal(owner, seed))
                .as("the month still has its $905.00 to spend, and only $500.00 of the row")
                .isEqualByComparingTo("1405.00");
        assertThat(
                        decimal(
                                json(owner.get("/api/periods/2026-08/summary"))
                                        .get("breakdown")
                                        .get("debtPayments")
                                        .get("plannedExtras")
                                        .get(0)
                                        .get("counted")))
                .as("logging a payment never moves What's left")
                .isEqualByComparingTo("2000.00");

        // Deleting the payment gives its part back.
        UUID paymentId = UUID.fromString(payment.get("id").asString());
        assertThat(owner.delete("/api/debts/" + seed.visa() + "/payments/" + paymentId).status())
                .isEqualTo(204);
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("0.0000");
        assertThat(augustTotal(owner, seed)).isEqualByComparingTo("2905.00");
    }

    @Test
    void a_row_in_a_past_month_counts_for_nothing_and_cannot_be_created() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode july = json(owner.get("/api/periods/2026-07/summary"));

        ApiResponse refused = plan(owner, null, "2026-07", "100.00", null);

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-month-past");
        // An existing one is history: listed, counted as nothing, and not editable.
        UUID history = pastRow(seed, "2026-07-01", "400.00", seed.visa());
        JsonNode listed = json(owner.get(BASE + "?month=2026-07")).get("content").get(0);
        assertThat(listed.get("id").asString()).isEqualTo(history.toString());
        assertThat(listed.get("counted").asString()).isEqualTo("0.0000");
        assertThat(json(owner.get("/api/periods/2026-07/summary")).get("left"))
                .isEqualTo(july.get("left"));
        ApiResponse edited =
                owner.patch(BASE + "/" + history, "{\"amount\":\"500.00\",\"version\":0}");
        assertThat(edited.status()).isEqualTo(422);
        assertThat(owner.delete(BASE + "/" + history).status()).as("history may go").isEqualTo(204);
    }

    // ------------------------------------------------------------------------------- overflow

    @Test
    void more_than_a_debt_owes_clears_it_and_the_rest_rolls_to_the_next_rung_the_same_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        BigDecimal decemberBefore = decemberTotal(owner, seed);

        // Rows already over the cap stay and the plan still rolls them on (#128 refuses new ones).
        pastRow(seed, "2026-12-01", "20000.00", seed.visa());

        JsonNode visa = months(owner, seed.visa()).get("2026-12");
        assertThat(decimal(visa.get("closingBalance")))
                .as("the Visa is paid off in December")
                .isLessThanOrEqualTo(BigDecimal.ZERO);
        assertThat(months(owner, seed.car()).get("2026-12").get("plannedExtra").isNull())
                .as("what the Visa could not take went to the next rung")
                .isFalse();
        assertThat(decemberTotal(owner, seed).subtract(decemberBefore))
                .as("all of the $20,000.00 was spent in December")
                .isEqualByComparingTo("20000.00");
    }

    @Test
    void a_row_for_a_debt_that_has_cleared_rolls_on_whole_and_says_so() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        // Paid off by a payment today, so by December it has cleared.
        assertThat(pay(owner, seed.visa(), TODAY, "6400.00", "").status()).isEqualTo(201);

        assertThat(plan(owner, seed.visa(), "2026-12", "400.00", null).status())
                .as("a new row for a debt already cleared is refused (#128)")
                .isEqualTo(422);
        UUID existing = pastRow(seed, "2026-12-01", "400.00", seed.visa());

        assertThat(json(owner.get(BASE)).get("content")).hasSize(1);
        assertThat(row(owner, existing).get("target").get("reason").asString())
                .isEqualTo("paid-off");
        assertThat(months(owner, seed.car()).get("2026-12").get("plannedExtra").asString())
                .as("the whole of it rolled on to the plan's top rung")
                .isEqualTo("400.0000");
    }

    // -------------------------------------------------------------------------- the target

    @Test
    void let_the_plan_decide_follows_the_strategy_and_is_never_stored() {
        Seed seed = seedWithASmallLoan();
        ApiClient owner = seed.household().owner();
        UUID row = UUID.fromString(plan(owner, null, "2026-08", "500.00", null).stringField("id"));

        assertThat(row(owner, row).get("target").get("debtId").asString())
                .as("avalanche: the dearest rate")
                .isEqualTo(seed.visa().toString());

        clock.moveTo(DEMO_TODAY.plusSeconds(60));
        long version = json(owner.get("/api/debt-plan")).get("version").asLong();
        assertThat(
                        owner.put(
                                        "/api/debt-plan",
                                        "{\"strategy\":\"SNOWBALL\",\"version\":" + version + "}")
                                .status())
                .isEqualTo(200);

        JsonNode snowball = row(owner, row);
        assertThat(snowball.get("target").get("debtId").asString())
                .as("snowball: the smallest balance, with the row unchanged")
                .isEqualTo(seed.small().toString());
        assertThat(snowball.get("debtId").isNull()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT debt_id FROM debt_planned_extras WHERE id = ?",
                                UUID.class,
                                row))
                .isNull();
        assertThat(
                        json(owner.get("/api/periods/2026-08/summary"))
                                .get("breakdown")
                                .get("debtPayments")
                                .get("plannedExtras")
                                .get(0)
                                .get("target")
                                .get("name")
                                .asString())
                .isEqualTo("Small loan");

        // The target is the rung that owes in the row's own month (#134): by December the small
        // loan has cleared under snowball, so a December row pays the next rung, not the name
        // that is top today.
        UUID december =
                UUID.fromString(plan(owner, null, "2026-12", "10.00", null).stringField("id"));
        assertThat(row(owner, december).get("target").get("debtId").asString())
                .isNotEqualTo(seed.small().toString());
    }

    @Test
    void money_no_rung_can_take_is_not_needed_and_is_not_committed() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        clock.moveTo(DEMO_TODAY);
        UUID debt = debt(owner, "Mortgage", "6180.00", "22.900", "185.00", "\"noRollOver\":true,");
        JsonNode before = json(owner.get("/api/periods/2026-12/summary"));

        // No rung can take it, so a new one cannot be planned: the most it can be is zero.
        assertThat(limit(owner, "2026-12", null, null)).isEqualByComparingTo("0");
        ApiResponse refused = plan(owner, null, "2026-12", "500.00", null);
        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-over-balance");

        // A row already there (made before the debt stopped taking roll-over) is kept.
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, debt_id, month, amount)"
                        + " VALUES (?, (SELECT id FROM households), NULL, DATE '2026-12-01',"
                        + " 500.00)",
                UUID.randomUUID());
        JsonNode kept = json(owner.get(BASE)).get("content").get(0);
        assertThat(kept.get("target").get("debtId").isNull()).isTrue();
        assertThat(kept.get("target").get("reason").asString()).isEqualTo("no-rung");
        assertThat(kept.get("counted").asString()).isEqualTo("0.0000");
        assertThat(
                        json(owner.get("/api/debt-plan"))
                                .get("plannedExtras")
                                .get(0)
                                .get("notNeeded")
                                .asBoolean())
                .isTrue();
        JsonNode after = json(owner.get("/api/periods/2026-12/summary"));
        assertThat(after.get("left")).as("not committed").isEqualTo(before.get("left"));
        assertThat(
                        after.get("breakdown")
                                .get("debtPayments")
                                .get("plannedExtras")
                                .get(0)
                                .get("counted")
                                .asString())
                .isEqualTo("0.0000");
        assertThat(debt).isNotNull();
    }

    // ---------------------------------------------------------------------- the link rules

    @Test
    void a_link_is_refused_when_the_month_the_debt_or_the_amounts_do_not_fit() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID december = id(plan(owner, null, "2026-12", "500.00", null));
        UUID visaAugust = id(plan(owner, seed.visa(), "2026-08", "300.00", null));
        UUID poolAugust = id(plan(owner, null, "2026-08", "300.00", null));

        assertRefused(link(owner, seed.visa(), "100.00", december, "100.00"), "month-differs");
        assertRefused(link(owner, seed.car(), "100.00", visaAugust, "100.00"), "other-debt");
        assertRefused(
                link(owner, seed.visa(), "100.00", poolAugust, "150.00"), "part-exceeds-payment");
        assertThat(link(owner, seed.visa(), "200.00", poolAugust, "200.00").status())
                .isEqualTo(201);
        assertRefused(
                link(owner, seed.car(), "200.00", poolAugust, "200.00"), "exceeds-planned-extra");
        assertThat(
                        owner.post(
                                        "/api/debts/" + seed.car() + "/payments",
                                        payment(TODAY, "100.00", "\"plannedExtraPart\":\"50.00\""))
                                .status())
                .as("a part with no planned extra")
                .isEqualTo(400);
        assertThat(
                        owner.post(
                                        "/api/debts/" + seed.car() + "/payments",
                                        payment(
                                                TODAY,
                                                "100.00",
                                                "\"plannedExtraId\":\"" + UUID.randomUUID() + "\""))
                                .status())
                .isEqualTo(404);
        assertThat(row(owner, poolAugust).get("paid").asString())
                .as("nothing refused was written")
                .isEqualTo("200.0000");
    }

    @Test
    void without_a_part_the_part_is_what_is_left_capped_at_the_payment() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra = id(plan(owner, null, "2026-08", "300.00", null));

        ApiResponse big =
                pay(owner, seed.visa(), TODAY, "1000.00", "\"plannedExtraId\":\"" + extra + "\"");
        assertThat(json(big).get("plannedExtraPart").asString()).isEqualTo("300.0000");
        ApiResponse none =
                pay(owner, seed.car(), TODAY, "100.00", "\"plannedExtraId\":\"" + extra + "\"");

        assertRefused(none, "exceeds-planned-extra");
    }

    @Test
    void a_correction_is_checked_against_the_link_it_leaves_and_never_trips_the_table() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra = id(plan(owner, null, "2026-08", "500.00", null));
        JsonNode payment = json(link(owner, seed.visa(), "400.00", extra, "300.00"));
        String path = "/api/debts/" + seed.visa() + "/payments/" + payment.get("id").asString();
        long version = payment.get("version").asLong();

        // A client that sets the link is refused; one that does not mention it is not (see
        // an_edit_that_does_not_mention_the_link...).
        ApiResponse lowered =
                owner.patch(
                        path,
                        "{\"amount\":\"200.00\",\"plannedExtraPart\":\"300.00\",\"version\":"
                                + version
                                + "}");
        assertRefused(lowered, "part-exceeds-payment");
        ApiResponse moved =
                owner.patch(
                        path,
                        "{\"paidDate\":\"2026-07-30\",\"plannedExtraId\":\""
                                + extra
                                + "\",\"version\":"
                                + version
                                + "}");
        assertRefused(moved, "month-differs");

        ApiResponse relinked =
                owner.patch(
                        path,
                        "{\"amount\":\"200.00\",\"plannedExtraPart\":\"150.00\",\"version\":"
                                + version
                                + "}");
        assertThat(relinked.status()).as(relinked.body()).isEqualTo(200);
        assertThat(json(relinked).get("plannedExtraPart").asString()).isEqualTo("150.0000");
        long next = json(relinked).get("version").asLong();

        ApiResponse cleared =
                owner.patch(path, "{\"plannedExtraId\":null,\"version\":" + next + "}");
        assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
        assertThat(json(cleared).get("plannedExtraId").isNull()).isTrue();
        assertThat(json(cleared).get("plannedExtraPart").isNull()).isTrue();
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void two_payments_to_two_debts_cannot_between_them_link_more_than_the_row() throws Exception {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        ApiClient member = seed.household().member();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 3; round++) {
                UUID extra = id(plan(owner, null, "2026-08", "1000.00", null));
                CountDownLatch go = new CountDownLatch(1);
                Callable<ApiResponse> onVisa =
                        () -> {
                            go.await();
                            return link(owner, seed.visa(), "600.00", extra, "600.00");
                        };
                Callable<ApiResponse> onCar =
                        () -> {
                            go.await();
                            return link(member, seed.car(), "600.00", extra, "600.00");
                        };
                Future<ApiResponse> first = pool.submit(onVisa);
                Future<ApiResponse> second = pool.submit(onCar);
                go.countDown();

                List<Integer> statuses = List.of(first.get().status(), second.get().status());

                assertThat(statuses)
                        .as("round %d: one fits and one does not", round)
                        .containsExactlyInAnyOrder(201, 422);
                assertThat(row(owner, extra).get("paid").asString()).isEqualTo("600.0000");
                owner.delete(BASE + "/" + extra);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------- archived, deleted, and unlinked

    @Test
    void an_archived_debts_row_is_kept_and_not_counted_until_it_is_unarchived() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        assertThat(owner.post("/api/debts/" + seed.car() + "/archive", "").status()).isEqualTo(200);
        JsonNode planBefore = json(owner.get("/api/debt-plan"));
        JsonNode budgetBefore = json(owner.get("/api/periods/2026-12/summary"));
        UUID rowId = seed.car();

        // A row cannot be created for an archived debt, so it is archived afterwards.
        assertThat(owner.post("/api/debts/" + seed.car() + "/unarchive", "").status())
                .isEqualTo(200);
        rowId = id(plan(owner, seed.car(), "2026-12", "700.00", null));
        assertThat(owner.post("/api/debts/" + seed.car() + "/archive", "").status()).isEqualTo(200);

        assertThat(json(owner.get("/api/debt-plan")))
                .as("the plan does not count it, or list it")
                .isEqualTo(planBefore);
        JsonNode budget = json(owner.get("/api/periods/2026-12/summary"));
        assertThat(budget.get("left")).isEqualTo(budgetBefore.get("left"));
        assertThat(json(owner.get(BASE)).get("content")).as("kept").hasSize(1);
        assertThat(row(owner, rowId).get("target").get("reason").asString()).isEqualTo("archived");
        assertThat(row(owner, rowId).get("counted").asString()).isEqualTo("0.0000");

        assertThat(owner.post("/api/debts/" + seed.car() + "/unarchive", "").status())
                .isEqualTo(200);
        assertThat(decimal(json(owner.get("/api/periods/2026-12/summary")).get("left")))
                .as("the car loan's $342.00 minimum is back, and the $700.00 with it")
                .isEqualByComparingTo(
                        decimal(budgetBefore.get("left"))
                                .subtract(new BigDecimal("342"))
                                .subtract(new BigDecimal("700")));
    }

    @Test
    void a_row_cannot_be_planned_for_an_archived_debt() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        owner.post("/api/debts/" + seed.car() + "/archive", "");

        ApiResponse refused = plan(owner, seed.car(), "2026-12", "700.00", null);

        assertThat(refused.status()).isEqualTo(409);
    }

    @Test
    void deleting_a_debt_deletes_its_rows_and_deleting_a_row_keeps_its_payments_unlinked() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID forCar = id(plan(owner, seed.car(), "2026-12", "700.00", null));
        UUID august = id(plan(owner, null, "2026-08", "500.00", null));
        JsonNode payment = json(link(owner, seed.visa(), "300.00", august, "300.00"));
        long version = payment.get("version").asLong();

        assertThat(owner.delete(BASE + "/" + august).status()).isEqualTo(204);

        JsonNode kept =
                json(owner.get("/api/debts/" + seed.visa() + "/payments")).get("content").get(0);
        assertThat(kept.get("id").asString())
                .as("the payment stays")
                .isEqualTo(payment.get("id").asString());
        assertThat(kept.get("plannedExtraId").isNull()).as("with its link cleared").isTrue();
        assertThat(kept.get("plannedExtraPart").isNull()).isTrue();
        assertThat(kept.get("version").asLong()).as("and a new version").isGreaterThan(version);
        assertThat(kept.get("amount").asString()).isEqualTo("300.0000");

        assertThat(owner.delete("/api/debts/" + seed.car()).status()).isEqualTo(204);
        assertThat(json(owner.get(BASE)).get("content"))
                .as("the car loan's row went with it")
                .isEmpty();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_planned_extras WHERE id = ?",
                                Long.class,
                                forCar))
                .isZero();
    }

    @Test
    void a_row_with_payments_cannot_move_or_go_below_what_is_paid_and_can_otherwise_change() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra = id(plan(owner, null, "2026-08", "500.00", null));
        link(owner, seed.visa(), "300.00", extra, "300.00");
        long version = row(owner, extra).get("version").asLong();

        assertThat(
                        owner.patch(
                                        BASE + "/" + extra,
                                        "{\"month\":\"2026-09\",\"version\":" + version + "}")
                                .stringField("code"))
                .isEqualTo("planned-extra-has-payments");
        assertThat(
                        owner.patch(
                                        BASE + "/" + extra,
                                        "{\"amount\":\"299.00\",\"version\":" + version + "}")
                                .stringField("code"))
                .isEqualTo("planned-extra-has-payments");
        assertThat(
                        owner.patch(
                                        BASE + "/" + extra,
                                        "{\"debtId\":\""
                                                + seed.visa()
                                                + "\",\"version\":"
                                                + version
                                                + "}")
                                .stringField("code"))
                .isEqualTo("planned-extra-has-payments");
        ApiResponse ok =
                owner.patch(
                        BASE + "/" + extra,
                        "{\"amount\":\"900.00\",\"note\":\"Tax refund\",\"version\":"
                                + version
                                + "}");
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(json(ok).get("amount").asString()).isEqualTo("900.0000");
        assertThat(json(ok).get("note").asString()).isEqualTo("Tax refund");
        assertThat(json(ok).get("remaining").asString()).isEqualTo("600.0000");

        UUID free = id(plan(owner, null, "2026-10", "100.00", null));
        long freeVersion = row(owner, free).get("version").asLong();
        ApiResponse moved =
                owner.patch(
                        BASE + "/" + free,
                        "{\"month\":\"2026-11\",\"debtId\":\""
                                + seed.car()
                                + "\",\"version\":"
                                + freeVersion
                                + "}");
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(json(moved).get("month").asString()).isEqualTo("2026-11");
        assertThat(json(moved).get("debtId").asString()).isEqualTo(seed.car().toString());
        assertThat(
                        owner.patch(
                                        BASE + "/" + free,
                                        "{\"amount\":\"1.00\",\"version\":" + freeVersion + "}")
                                .stringField("code"))
                .as("a stale version")
                .isEqualTo("stale-version");
        assertThat(
                        owner.patch(
                                        BASE + "/" + free,
                                        "{\"month\":\"2026-06\",\"version\":"
                                                + (freeVersion + 1)
                                                + "}")
                                .stringField("code"))
                .isEqualTo("planned-extra-month-past");
    }

    // ------------------------------------------------------------ list, filters and validation

    @Test
    void the_list_is_paged_filtered_and_sorted_by_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        plan(owner, null, "2027-02", "30.00", null);
        plan(owner, seed.car(), "2026-12", "10.00", null);
        plan(owner, null, "2026-12", "20.00", null);

        JsonNode all = json(owner.get(BASE));
        assertThat(all.get("totalElements").asInt()).isEqualTo(3);
        assertThat(all.get("size").asInt()).isEqualTo(50);
        assertThat(months(all)).containsExactly("2026-12", "2026-12", "2027-02");
        assertThat(json(owner.get(BASE + "?month=2026-12")).get("content")).hasSize(2);
        assertThat(json(owner.get(BASE + "?from=2027-01")).get("content")).hasSize(1);
        assertThat(json(owner.get(BASE + "?debtId=" + seed.car())).get("content")).hasSize(1);
        assertThat(json(owner.get(BASE + "?debtId=" + UUID.randomUUID())).get("content")).isEmpty();
        JsonNode paged = json(owner.get(BASE + "?size=1&page=2"));
        assertThat(paged.get("content")).hasSize(1);
        assertThat(paged.get("totalPages").asInt()).isEqualTo(3);
        assertThat(json(owner.get(BASE + "?size=9999")).get("size").asInt()).isEqualTo(200);
        assertThat(owner.get(BASE + "?month=nope").status()).isEqualTo(400);
    }

    @Test
    void input_is_validated_at_the_edge() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();

        assertThat(owner.post(BASE, "{\"amount\":\"10.00\"}").status())
                .as("no month")
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"2026-12\"}").status())
                .as("no amount")
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"2026-12\",\"amount\":\"ten\"}").status())
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"2026-12\",\"amount\":10}").status())
                .as("a JSON number is not an amount")
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"2026-12\",\"amount\":\"0.00\"}").status())
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"2026-13\",\"amount\":\"10.00\"}").status())
                .isEqualTo(400);
        assertThat(owner.post(BASE, "{\"month\":\"1800-01\",\"amount\":\"10.00\"}").status())
                .isEqualTo(400);
        assertThat(
                        owner.post(
                                        BASE,
                                        "{\"month\":\"2026-12\",\"amount\":\"10.00\",\"householdId\":\""
                                                + UUID.randomUUID()
                                                + "\"}")
                                .status())
                .as("a household is never a field")
                .isEqualTo(400);
        assertThat(
                        owner.post(
                                        BASE,
                                        "{\"month\":\"2026-12\",\"amount\":\"10.00\",\"note\":\""
                                                + "x".repeat(501)
                                                + "\"}")
                                .status())
                .isEqualTo(400);
        assertThat(plan(owner, UUID.randomUUID(), "2026-12", "10.00", null).status())
                .as("a debt that is nobody's")
                .isEqualTo(404);
        assertThat(owner.patch(BASE + "/" + UUID.randomUUID(), "{\"version\":0}").status())
                .isEqualTo(404);
        assertThat(owner.delete(BASE + "/" + UUID.randomUUID()).status()).isEqualTo(404);
        assertThat(owner.get(BASE).body()).contains("\"totalElements\":0");
        assertThat(seed.visa()).isNotNull();
    }

    @Test
    void a_household_holds_at_most_six_hundred_rows() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " SELECT gen_random_uuid(), (SELECT id FROM households), DATE '2026-12-01',"
                        + " 1.00 FROM generate_series(1, 600)");

        ApiResponse refused = plan(owner, null, "2026-12", "10.00", null);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-limit-reached");
    }

    // ------------------------------------------------------------- who may, and on which transport

    @Test
    void a_viewer_reads_everything_and_writes_nothing() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        ApiClient viewer = seed.household().viewer();
        UUID extra = id(plan(owner, null, "2026-12", "500.00", null));

        assertThat(viewer.get(BASE).status()).isEqualTo(200);
        assertThat(json(viewer.get(BASE)).get("content")).hasSize(1);
        assertThat(viewer.get("/api/debt-plan").status()).isEqualTo(200);
        ApiResponse created = plan(viewer, null, "2026-12", "10.00", null);
        assertThat(created.status()).isEqualTo(403);
        assertThat(created.stringField("code")).isEqualTo("read-only-role");
        assertThat(viewer.patch(BASE + "/" + extra, "{\"amount\":\"1.00\",\"version\":0}").status())
                .isEqualTo(403);
        assertThat(viewer.delete(BASE + "/" + extra).status()).isEqualTo(403);
        assertThat(link(viewer, seed.visa(), "10.00", extra, "10.00").status())
                .as("nor may a viewer log a payment that fulfils one")
                .isEqualTo(403);
        assertThat(json(owner.get(BASE)).get("content")).hasSize(1);
    }

    @Test
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra = id(plan(owner, null, "2026-12", "500.00", null));
        ApiClient forged = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();

        ApiResponse create = plan(forged, null, "2026-12", "10.00", null);
        ApiResponse patch = forged.patch(BASE + "/" + extra, "{\"amount\":\"1.00\",\"version\":0}");
        ApiResponse delete = forged.delete(BASE + "/" + extra);

        for (ApiResponse refused : List.of(create, patch, delete)) {
            assertThat(refused.status()).isEqualTo(403);
            assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        }
        assertThat(json(owner.get(BASE)).get("content")).hasSize(1);
        assertThat(row(owner, extra).get("amount").asString()).isEqualTo("500.0000");
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        Household household = seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        Seed seed = seedDemo(household, TODAY, true);

        ApiResponse created = plan(phone, null, "2026-12", "500.00", null);
        assertThat(created.status()).as("CSRF does not apply to a bearer request").isEqualTo(201);
        UUID extra = id(created);
        assertThat(viewersPhone.get(BASE).status()).isEqualTo(200);
        assertThat(plan(viewersPhone, null, "2026-12", "10.00", null).status()).isEqualTo(403);
        assertThat(viewersPhone.delete(BASE + "/" + extra).status()).isEqualTo(403);
        assertThat(
                        phone.patch(BASE + "/" + extra, "{\"amount\":\"600.00\",\"version\":0}")
                                .status())
                .isEqualTo(200);
        assertThat(link(phone, seed.visa(), "10.00", UUID.randomUUID(), "10.00").status())
                .isEqualTo(404);
        assertThat(phone.delete(BASE + "/" + extra).status()).isEqualTo(204);
    }

    @Test
    void nothing_is_served_to_an_unauthenticated_caller() {
        seedDemo();

        ApiClient stranger = browser();
        assertThat(stranger.get(BASE).status()).isEqualTo(401);
        assertThat(plan(stranger, null, "2026-12", "10.00", null).status()).isEqualTo(401);
        assertThat(stranger.patch(BASE + "/" + UUID.randomUUID(), "{\"version\":0}").status())
                .isEqualTo(401);
        assertThat(stranger.delete(BASE + "/" + UUID.randomUUID()).status()).isEqualTo(401);
    }

    @Test
    void another_households_rows_are_nothing_to_this_one() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID theirs = otherHouseholdsRow();
        UUID mine = id(plan(owner, null, "2026-12", "500.00", null));

        assertThat(json(owner.get(BASE)).get("content")).hasSize(1);
        assertThat(owner.patch(BASE + "/" + theirs, "{\"amount\":\"1.00\",\"version\":0}").status())
                .isEqualTo(404);
        assertThat(owner.delete(BASE + "/" + theirs).status()).isEqualTo(404);
        assertThat(link(owner, seed.visa(), "10.00", theirs, "10.00").status())
                .as("a link to another household's row is a 404, not a refusal that says it exists")
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_planned_extras WHERE id = ?",
                                Long.class,
                                theirs))
                .as("and it was not touched")
                .isEqualTo(1L);
        assertThat(mine).isNotEqualTo(theirs);
    }

    @Test
    void another_households_debt_or_row_is_a_404_identical_to_an_id_that_is_nobodys() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        otherHouseholdsRow();
        UUID theirDebt = otherHouseholdsDebt();
        UUID theirRow =
                jdbc.queryForObject(
                        "SELECT id FROM debt_planned_extras WHERE household_id <>"
                                + " (SELECT household_id FROM household_members m JOIN users u ON"
                                + " u.id = m.user_id WHERE u.email = ? )",
                        UUID.class,
                        OWNER_EMAIL);
        UUID mine = id(plan(owner, null, "2026-08", "500.00", null));
        JsonNode payment = json(pay(owner, seed.visa(), TODAY, "100.00", ""));
        String paymentPath =
                "/api/debts/" + seed.visa() + "/payments/" + payment.get("id").asString();
        long version = payment.get("version").asLong();
        long rowVersion = row(owner, mine).get("version").asLong();
        UUID nobody = UUID.randomUUID();

        ApiResponse theirDebtCreate = plan(owner, theirDebt, "2026-12", "10.00", null);
        ApiResponse nobodyCreate = plan(owner, nobody, "2026-12", "10.00", null);
        ApiResponse theirDebtPatch =
                owner.patch(
                        BASE + "/" + mine,
                        "{\"debtId\":\"" + theirDebt + "\",\"version\":" + rowVersion + "}");
        ApiResponse nobodyPatch =
                owner.patch(
                        BASE + "/" + mine,
                        "{\"debtId\":\"" + nobody + "\",\"version\":" + rowVersion + "}");
        ApiResponse theirLink =
                owner.patch(
                        paymentPath,
                        "{\"plannedExtraId\":\"" + theirRow + "\",\"version\":" + version + "}");
        ApiResponse nobodyLink =
                owner.patch(
                        paymentPath,
                        "{\"plannedExtraId\":\"" + nobody + "\",\"version\":" + version + "}");

        assertThat(theirDebtCreate.status()).isEqualTo(404);
        assertThat(theirDebtPatch.status()).isEqualTo(404);
        assertThat(theirLink.status()).isEqualTo(404);
        assertThat(theirDebtCreate.bodyWithoutCorrelationId())
                .isEqualTo(nobodyCreate.bodyWithoutCorrelationId());
        assertThat(theirDebtPatch.bodyWithoutCorrelationId())
                .isEqualTo(nobodyPatch.bodyWithoutCorrelationId());
        assertThat(theirLink.bodyWithoutCorrelationId())
                .isEqualTo(nobodyLink.bodyWithoutCorrelationId());
        JsonNode theirs = json(owner.get(BASE + "?debtId=" + theirDebt));
        assertThat(theirs.get("content")).isEmpty();
        assertThat(theirs.get("totalElements").asInt()).isZero();
    }

    @Test
    void deleting_a_debt_with_payments_linked_to_its_row_and_to_a_pool_row_errors_nowhere() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID visaRow = id(plan(owner, seed.visa(), "2026-08", "400.00", null));
        UUID pool = id(plan(owner, null, "2026-08", "600.00", null));
        link(owner, seed.visa(), "100.00", visaRow, "100.00");
        link(owner, seed.visa(), "150.00", pool, "150.00");
        JsonNode other = json(link(owner, seed.car(), "200.00", pool, "200.00"));

        assertThat(owner.delete("/api/debts/" + seed.visa()).status()).isEqualTo(204);

        JsonNode kept =
                json(owner.get("/api/debts/" + seed.car() + "/payments")).get("content").get(0);
        assertThat(kept.get("id").asString()).isEqualTo(other.get("id").asString());
        assertThat(kept.get("plannedExtraId").asString())
                .as("the other debt's link stays")
                .isEqualTo(pool.toString());
        assertThat(kept.get("plannedExtraPart").asString()).isEqualTo("200.0000");
        assertThat(row(owner, pool).get("paid").asString()).isEqualTo("200.0000");
        assertThat(json(owner.get(BASE)).get("content")).hasSize(1);
    }

    @Test
    void two_creates_at_the_cap_cannot_both_fit() throws Exception {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        ApiClient member = seed.household().member();
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " SELECT gen_random_uuid(), (SELECT id FROM households), DATE '2026-12-01',"
                        + " 1.00 FROM generate_series(1, 599)");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<ApiResponse> first =
                    pool.submit(
                            () -> {
                                go.await();
                                return plan(owner, null, "2026-12", "10.00", null);
                            });
            Future<ApiResponse> second =
                    pool.submit(
                            () -> {
                                go.await();
                                return plan(member, null, "2026-12", "10.00", null);
                            });
            go.countDown();

            assertThat(List.of(first.get().status(), second.get().status()))
                    .containsExactlyInAnyOrder(201, 409);
            assertThat(count("SELECT count(*) FROM debt_planned_extras")).isEqualTo(600L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void a_note_alone_takes_no_snapshot_and_a_real_change_does() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        clock.moveTo(DEMO_TODAY.plusSeconds(5));
        UUID extra = id(plan(owner, null, "2026-12", "100.00", null));
        long snapshots = count("SELECT count(*) FROM payoff_plan_snapshots");
        long version = row(owner, extra).get("version").asLong();

        clock.moveTo(DEMO_TODAY.plusSeconds(10));
        ApiResponse noted =
                owner.patch(BASE + "/" + extra, "{\"note\":\"Bonus\",\"version\":" + version + "}");
        assertThat(noted.status()).isEqualTo(200);
        assertThat(json(noted).get("note").asString()).isEqualTo("Bonus");
        assertThat(count("SELECT count(*) FROM payoff_plan_snapshots")).isEqualTo(snapshots);

        clock.moveTo(DEMO_TODAY.plusSeconds(20));
        owner.patch(
                BASE + "/" + extra,
                "{\"amount\":\"100.00\",\"version\":" + json(noted).get("version").asLong() + "}");
        assertThat(count("SELECT count(*) FROM payoff_plan_snapshots"))
                .as("same amount")
                .isEqualTo(snapshots);
        clock.moveTo(DEMO_TODAY.plusSeconds(30));
        owner.patch(
                BASE + "/" + extra,
                "{\"amount\":\"150.00\",\"version\":" + json(noted).get("version").asLong() + "}");
        assertThat(count("SELECT count(*) FROM payoff_plan_snapshots")).isEqualTo(snapshots + 1);
    }

    @Test
    void a_retarget_into_another_currency_needs_the_amount_said_again() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        ApiResponse euro =
                owner.post(
                        "/api/debts",
                        "{\"name\":\"Euro loan\",\"kind\":\"INSTALLMENT\",\"type\":\"PERSONAL_LOAN\","
                                + "\"currency\":\"EUR\",\"balance\":\"1000.00\",\"balanceDate\":\""
                                + TODAY
                                + "\",\"apr\":\"5.000\",\"minimumPayment\":\"50.00\"}");
        assertThat(euro.status()).as(euro.body()).isEqualTo(201);
        UUID eur = id(euro);
        UUID extra = id(plan(owner, null, "2026-12", "100.00", null));
        long version = row(owner, extra).get("version").asLong();

        ApiResponse refused =
                owner.patch(
                        BASE + "/" + extra,
                        "{\"debtId\":\"" + eur + "\",\"version\":" + version + "}");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-amount-required");
        ApiResponse ok =
                owner.patch(
                        BASE + "/" + extra,
                        "{\"debtId\":\""
                                + eur
                                + "\",\"amount\":\"90.00\",\"version\":"
                                + version
                                + "}");
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(json(ok).get("currency").asString()).isEqualTo("EUR");
    }

    @Test
    void
            an_edit_that_does_not_mention_the_link_follows_it_where_it_can_and_drops_it_where_it_cannot() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID extra = id(plan(owner, null, "2026-08", "500.00", null));
        JsonNode payment = json(link(owner, seed.visa(), "400.00", extra, "300.00"));
        String path = "/api/debts/" + seed.visa() + "/payments/" + payment.get("id").asString();

        ApiResponse lowered =
                owner.patch(
                        path,
                        "{\"amount\":\"200.00\",\"version\":"
                                + payment.get("version").asLong()
                                + "}");
        assertThat(lowered.status()).as(lowered.body()).isEqualTo(200);
        assertThat(json(lowered).get("plannedExtraPart").asString()).isEqualTo("200.0000");
        assertThat(json(lowered).get("plannedExtraId").asString()).isEqualTo(extra.toString());

        ApiResponse moved =
                owner.patch(
                        path,
                        "{\"paidDate\":\"2026-07-30\",\"version\":"
                                + json(lowered).get("version").asLong()
                                + "}");
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(json(moved).get("plannedExtraId").isNull()).isTrue();
        assertThat(json(moved).get("plannedExtraPart").isNull()).isTrue();
        assertThat(row(owner, extra).get("paid").asString()).isEqualTo("0.0000");
    }

    @Test
    void a_huge_page_number_is_an_empty_page_and_not_a_500() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        plan(owner, null, "2026-12", "10.00", null);

        ApiResponse far = owner.get(BASE + "?page=2147483647&size=200");

        assertThat(far.status()).isEqualTo(200);
        assertThat(json(far).get("content")).isEmpty();
        assertThat(json(far).get("totalElements").asInt()).isEqualTo(1);
    }

    // ------------------------------------------------------------ the plan history (#73) and #68

    @Test
    void a_planned_extra_writes_a_snapshot_that_is_neither_a_start_nor_a_marker() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        // A custom plan: under it every plan snapshot is a marker, which is the case that would
        // add one for a snapshot that changed nothing else.
        clock.moveTo(DEMO_TODAY.plusSeconds(10));
        long version = json(owner.get("/api/debt-plan")).get("version").asLong();
        assertThat(
                        owner.put(
                                        "/api/debt-plan",
                                        "{\"strategy\":\"CUSTOM\",\"customOrder\":[\""
                                                + seed.car()
                                                + "\"],\"extraAmount\":\"260.00\",\"version\":"
                                                + version
                                                + "}")
                                .status())
                .isEqualTo(200);
        clock.moveTo(DEMO_TODAY.plusSeconds(20));
        version = json(owner.get("/api/debt-plan")).get("version").asLong();
        owner.put(
                "/api/debt-plan",
                "{\"strategy\":\"CUSTOM\",\"customOrder\":[\""
                        + seed.visa()
                        + "\"],\"extraAmount\":\"260.00\",\"version\":"
                        + version
                        + "}");
        job.rebuildStale();
        JsonNode before = json(owner.get("/api/debt-plan/history?range=all"));
        long snapshotsBefore = count("SELECT count(*) FROM payoff_plan_snapshots");
        long dirtyBefore = count("SELECT count(*) FROM net_worth_dirty");

        clock.moveTo(DEMO_TODAY.plusSeconds(30));
        assertThat(plan(owner, null, "2026-12", "2000.00", null).status()).isEqualTo(201);
        clock.moveTo(DEMO_TODAY.plusSeconds(40));
        UUID second = id(plan(owner, seed.car(), "2027-01", "100.00", null));
        clock.moveTo(DEMO_TODAY.plusSeconds(50));
        assertThat(owner.delete(BASE + "/" + second).status()).isEqualTo(204);

        assertThat(count("SELECT count(*) FROM payoff_plan_snapshots") - snapshotsBefore)
                .as("every write writes one, for the one currency")
                .isEqualTo(3L);
        assertThat(
                        count(
                                "SELECT count(*) FROM payoff_plan_snapshots WHERE cause ="
                                        + " 'PLANNED_EXTRA'"))
                .isEqualTo(3L);
        assertThat(count("SELECT count(*) FROM net_worth_dirty"))
                .as("nothing a rebuilt history reads changed, so nothing is marked")
                .isEqualTo(dirtyBefore);
        JsonNode after = json(owner.get("/api/debt-plan/history?range=all"));
        assertThat(after.get("milestones"))
                .as("no marker for a snapshot that changed only a planned extra")
                .isEqualTo(before.get("milestones"));
        assertThat(after.get("startsOn")).isEqualTo(before.get("startsOn"));
    }

    @Test
    void a_planned_extra_alone_does_not_start_a_plans_history() {
        Seed seed = seedDemo(seedHousehold(), TODAY, false);
        ApiClient owner = seed.household().owner();

        plan(owner, null, "2026-12", "2000.00", null);
        job.rebuildStale();

        assertThat(
                        count(
                                "SELECT count(*) FROM payoff_plan_snapshots WHERE cause = 'PLANNED_EXTRA'"))
                .isEqualTo(1L);
        assertThat(json(owner.get("/api/debt-plan/history?range=all")).get("startsOn").isNull())
                .as("a household that never saved a plan has none to chart")
                .isTrue();
        assertThat(seed.visa()).isNotNull();
    }

    @Test
    void the_months_paid_say_how_much_of_each_was_a_planned_extra() {
        // The debts are known from May and the plan started in May, so July is a month the line
        // is drawn over.
        Seed seed = seedDemo(seedHousehold(), "2026-05-01", false);
        ApiClient owner = seed.household().owner();
        jdbc.update(
                "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                        + " monthly_amount, currency)"
                        + " VALUES (gen_random_uuid(), (SELECT id FROM households),"
                        + " TIMESTAMPTZ '2026-05-10T09:00:00Z', 'AVALANCHE', 905.00, 'USD')");
        UUID july = pastRow(seed, "2026-07-01", "800.00", null);
        // Logged in July, when the row was current, and the payment before it was a plain one.
        assertThat(pay(owner, seed.visa(), "2026-07-10", "250.00", "").status()).isEqualTo(201);
        ApiResponse linked =
                pay(
                        owner,
                        seed.visa(),
                        "2026-07-15",
                        "700.00",
                        "\"plannedExtraId\":\"" + july + "\",\"plannedExtraPart\":\"500.00\"");
        assertThat(linked.status()).as(linked.body()).isEqualTo(201);
        job.rebuildStale();

        JsonNode months = json(owner.get("/api/debt-plan/history?range=all")).get("paidByMonth");

        JsonNode julyRow = null;
        JsonNode juneRow = null;
        for (JsonNode month : months) {
            if (month.get("month").asString().equals("2026-07")) {
                julyRow = month;
            }
            if (month.get("month").asString().equals("2026-06")) {
                juneRow = month;
            }
        }
        assertThat(julyRow).isNotNull();
        assertThat(decimal(julyRow.get("paid"))).isEqualByComparingTo("950.00");
        assertThat(julyRow.get("plannedExtra").asString()).isEqualTo("500.0000");
        if (juneRow != null) {
            assertThat(juneRow.get("plannedExtra").isNull()).as("none linked").isTrue();
        }
    }

    // ----------------------------------------------------------------- the table's own checks

    @Test
    void the_table_refuses_what_the_service_would_have() {
        Seed seed = seedDemo();
        UUID household = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        UUID row = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " VALUES (?, ?, DATE '2026-12-01', 100.00)",
                row,
                household);

        assertRefusedByTheTable(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " VALUES (gen_random_uuid(), ?, DATE '2026-12-01', 0)",
                household);
        assertRefusedByTheTable(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " VALUES (gen_random_uuid(), ?, DATE '2026-12-15', 5)",
                household);
        assertRefusedByTheTable(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " VALUES (gen_random_uuid(), ?, DATE '1899-12-01', 5)",
                household);
        assertRefusedByTheTable(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount, note)"
                        + " VALUES (gen_random_uuid(), ?, DATE '2026-12-01', 5, '  ')",
                household);
        assertRefusedByTheTable(
                "INSERT INTO debt_planned_extras (id, household_id, debt_id, month, amount)"
                        + " VALUES (gen_random_uuid(), gen_random_uuid(), ?, DATE '2026-12-01', 5)",
                seed.visa());
        UUID payment =
                UUID.fromString(
                        json(pay(seed.household().owner(), seed.visa(), TODAY, "100.00", ""))
                                .get("id")
                                .asString());
        assertRefusedByTheTable(
                "UPDATE debt_payments SET planned_extra_id = '" + row + "' WHERE id = ?", payment);
        assertRefusedByTheTable(
                "UPDATE debt_payments SET planned_extra_part = 10 WHERE id = ?", payment);
        assertRefusedByTheTable(
                "UPDATE debt_payments SET planned_extra_id = '"
                        + row
                        + "', planned_extra_part = 100.01 WHERE id = ?",
                payment);
        assertRefusedByTheTable(
                "UPDATE debt_payments SET planned_extra_id = '"
                        + row
                        + "', planned_extra_part = 0 WHERE id = ?",
                payment);
        jdbc.update(
                "UPDATE debt_payments SET planned_extra_id = ?, planned_extra_part = 100.00"
                        + " WHERE id = ?",
                row,
                payment);

        jdbc.update("DELETE FROM debt_planned_extras WHERE id = ?", row);

        assertThat(
                        jdbc.queryForMap(
                                "SELECT planned_extra_id, planned_extra_part, version FROM"
                                        + " debt_payments WHERE id = ?",
                                payment))
                .containsEntry("planned_extra_id", null)
                .containsEntry("planned_extra_part", null);
    }

    // ------------------------------------------------------------- the debt page's own line (#126)

    @Test
    void the_debt_page_has_no_in_your_plan_line_without_a_planned_extra() {
        Seed seed = seedDemo();

        JsonNode detail = json(seed.household().owner().get("/api/debts/" + seed.visa()));

        assertThat(detail.get("inYourPlan").isArray()).isTrue();
        assertThat(detail.get("inYourPlan")).isEmpty();
        assertThat(detail.get("pace")).isNotEmpty();
    }

    @Test
    void a_debts_own_planned_extra_draws_the_in_your_plan_line_below_the_pace_line() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode before = json(owner.get("/api/debts/" + seed.visa()));
        assertThat(plan(owner, seed.visa(), "2026-12", "2000.00", null).status()).isEqualTo(201);

        JsonNode after = json(owner.get("/api/debts/" + seed.visa()));

        JsonNode line = after.get("inYourPlan");
        assertThat(line).isNotEmpty();
        assertThat(after.get("pace"))
                .as("Gone by and the pace line stay the debt's own terms")
                .isEqualTo(before.get("pace"));
        Map<String, BigDecimal> planned = balances(line);
        Map<String, BigDecimal> pace = balances(after.get("pace"));
        assertThat(planned.get("2027-01")).isLessThan(pace.get("2027-01"));
        assertThat(planned.get("2026-12"))
                .as("December opens before December's payment")
                .isEqualByComparingTo(pace.get("2026-12"));
        JsonNode last = line.get(line.size() - 1);
        JsonNode paceLast = after.get("pace").get(after.get("pace").size() - 1);
        assertThat(decimal(last.get("balance"))).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(last.get("month").asString())
                .isLessThanOrEqualTo(paceLast.get("month").asString());
        assertThat(after.get("seriesMonthStride").asInt()).isPositive();
    }

    @Test
    void a_let_the_plan_decide_row_draws_the_line_on_the_debt_it_reaches() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        assertThat(plan(owner, null, "2026-12", "2000.00", null).status()).isEqualTo(201);

        assertThat(json(owner.get("/api/debts/" + seed.visa())).get("inYourPlan"))
                .as("avalanche's top rung")
                .isNotEmpty();
    }

    @Test
    void another_households_planned_extra_does_not_draw_the_line() {
        Seed seed = seedDemo();
        otherHouseholdsRow();

        assertThat(
                        json(seed.household().owner().get("/api/debts/" + seed.visa()))
                                .get("inYourPlan"))
                .isEmpty();
    }

    @Test
    void the_plans_balance_chart_drops_after_a_planned_extra_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        Map<String, BigDecimal> before = balances(selectedSeries(owner));

        assertThat(plan(owner, null, "2026-12", "2000.00", null).status()).isEqualTo(201);
        Map<String, BigDecimal> after = balances(selectedSeries(owner));

        assertThat(after.get("2026-12")).isEqualByComparingTo(before.get("2026-12"));
        assertThat(after.get("2027-01")).isLessThan(before.get("2027-01"));
    }

    private JsonNode selectedSeries(ApiClient owner) {
        return json(owner.get("/api/debt-plan"))
                .get("currencies")
                .get(0)
                .get("selected")
                .get("series");
    }

    private static Map<String, BigDecimal> balances(JsonNode series) {
        Map<String, BigDecimal> byMonth = new LinkedHashMap<>();
        for (JsonNode point : series) {
            byMonth.put(point.get("month").asString(), decimal(point.get("balance")));
        }
        return byMonth;
    }

    // ------------------------------------------------------------------------------ fixtures

    private record Seed(Household household, UUID visa, UUID car, UUID student, UUID small) {}

    /** The demo household's three debts, an extra of $260.00, on the demo day. */
    private Seed seedDemo() {
        return seedDemo(seedHousehold(), TODAY, true);
    }

    /**
     * The same, for a household already seeded (a phone's token has to be issued at real time,
     * before the clock moves) and from {@code since}, and with or without a saved plan.
     */
    private Seed seedDemo(Household household, String since, boolean withPlan) {
        ApiClient owner = household.owner();
        clock.moveTo(DEMO_TODAY);
        UUID visa = debt(owner, "Visa", "6180.00", "22.900", "185.00", "", since);
        UUID car = debt(owner, "Car loan", "10650.00", "6.490", "342.00", "", since);
        UUID student = debt(owner, "Student loan", "9650.00", "4.500", "118.00", "", since);
        if (withPlan) {
            setExtra(owner, "260.00");
        }
        return new Seed(household, visa, car, student, null);
    }

    /** A Visa, a car loan and a small cheap loan, so the two strategies disagree. */
    private Seed seedWithASmallLoan() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        clock.moveTo(DEMO_TODAY);
        UUID visa = debt(owner, "Visa", "6180.00", "22.900", "185.00", "");
        UUID car = debt(owner, "Car loan", "10650.00", "6.490", "342.00", "");
        UUID small = debt(owner, "Small loan", "1200.00", "3.000", "50.00", "");
        setExtra(owner, "260.00");
        return new Seed(household, visa, car, null, small);
    }

    private UUID debt(
            ApiClient owner,
            String name,
            String balance,
            String apr,
            String minimum,
            String extraFields) {
        return debt(owner, name, balance, apr, minimum, extraFields, TODAY);
    }

    private UUID debt(
            ApiClient owner,
            String name,
            String balance,
            String apr,
            String minimum,
            String extraFields,
            String since) {
        ApiResponse created =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","type":"CREDIT_CARD",%s"balance":"%s",
                         "balanceDate":"%s","apr":"%s","minimumPayment":"%s"}
                        """
                                .formatted(name, extraFields, balance, since, apr, minimum));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private void setExtra(ApiClient owner, String amount) {
        long version = json(owner.get("/api/debt-plan")).get("version").asLong();
        ApiResponse put =
                owner.put(
                        "/api/debt-plan",
                        "{\"strategy\":\"AVALANCHE\",\"extraAmount\":\""
                                + amount
                                + "\",\"version\":"
                                + version
                                + "}");
        assertThat(put.status()).as(put.body()).isEqualTo(200);
    }

    private ApiResponse plan(
            ApiClient client, UUID debt, String month, String amount, String note) {
        return client.post(
                BASE,
                "{\"month\":\"%s\",\"amount\":\"%s\"%s%s}"
                        .formatted(
                                month,
                                amount,
                                debt == null ? "" : ",\"debtId\":\"" + debt + "\"",
                                note == null ? "" : ",\"note\":\"" + note + "\""));
    }

    private static String payment(String date, String amount, String extra) {
        return "{\"paidDate\":\"%s\",\"amount\":\"%s\"%s}"
                .formatted(date, amount, extra.isEmpty() ? "" : "," + extra);
    }

    private ApiResponse pay(ApiClient client, UUID debt, String date, String amount, String extra) {
        return client.post("/api/debts/" + debt + "/payments", payment(date, amount, extra));
    }

    private ApiResponse link(ApiClient client, UUID debt, String amount, UUID extra, String part) {
        return pay(
                client,
                debt,
                TODAY,
                amount,
                "\"plannedExtraId\":\"" + extra + "\",\"plannedExtraPart\":\"" + part + "\"");
    }

    private static void assertRefused(ApiResponse response, String reason) {
        assertThat(response.status()).as(response.body()).isEqualTo(422);
        assertThat(response.stringField("code")).isEqualTo("planned-extra-link-invalid");
        assertThat(response.body()).contains("\"reason\":\"" + reason + "\"");
    }

    private void assertRefusedByTheTable(String sql, Object argument) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(sql, argument))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static UUID id(ApiResponse created) {
        return UUID.fromString(created.stringField("id"));
    }

    private JsonNode row(ApiClient owner, UUID id) {
        for (JsonNode candidate : json(owner.get(BASE)).get("content")) {
            if (candidate.get("id").asString().equals(id.toString())) {
                return candidate;
            }
        }
        throw new AssertionError("no planned extra " + id);
    }

    private static List<String> months(JsonNode page) {
        List<String> months = new ArrayList<>();
        for (JsonNode row : page.get("content")) {
            months.add(row.get("month").asString());
        }
        return months;
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    private static BigDecimal decimal(JsonNode node) {
        return new BigDecimal(node.asString());
    }

    private static JsonNode rung(JsonNode selected, String name) {
        for (JsonNode rung : selected.get("rungs")) {
            if (rung.get("name").asString().equals(name)) {
                return rung;
            }
        }
        throw new AssertionError("no rung " + name);
    }

    /** A debt's schedule rows by month, from the plan's rows. */
    private Map<String, JsonNode> months(ApiClient owner, UUID debt) {
        JsonNode schedule = json(owner.get("/api/debts/" + debt + "/schedule"));
        assertThat(schedule.get("source").asString()).isEqualTo("PLAN");
        Map<String, JsonNode> months = new LinkedHashMap<>();
        for (JsonNode year : schedule.get("years")) {
            for (JsonNode month : year.get("months")) {
                months.put(month.get("month").asString(), month);
            }
        }
        return months;
    }

    private Map<String, String> budgets(ApiClient owner, String... periods) {
        Map<String, String> bodies = new LinkedHashMap<>();
        for (String period : periods) {
            bodies.put(period, owner.get("/api/periods/" + period + "/summary").body());
        }
        return bodies;
    }

    /** What the plan pays in August across the three debts. */
    private BigDecimal augustTotal(ApiClient owner, Seed seed) {
        return monthTotal(owner, seed, "2026-08");
    }

    private BigDecimal decemberTotal(ApiClient owner, Seed seed) {
        return monthTotal(owner, seed, "2026-12");
    }

    private BigDecimal monthTotal(ApiClient owner, Seed seed, String month) {
        BigDecimal total = BigDecimal.ZERO;
        for (UUID debt : new UUID[] {seed.visa(), seed.car(), seed.student()}) {
            JsonNode row = months(owner, debt).get(month);
            if (row != null) {
                total = total.add(decimal(row.get("paid")));
            }
        }
        return total;
    }

    /** A row in a month that has passed, written around the application as history is. */
    private UUID pastRow(Seed seed, String month, String amount, UUID debt) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, debt_id, month, amount)"
                        + " VALUES (?, (SELECT id FROM households), ?, ?::date, ?::numeric)",
                id,
                debt,
                month,
                amount);
        return id;
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    /** A debt in the second household, which {@link #otherHouseholdsRow} must have made. */
    private UUID otherHouseholdsDebt() {
        UUID debt = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, (SELECT id FROM households WHERE name = 'Elsewhere'),"
                        + " 'Their Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'USD', 20.000, 25.00,"
                        + " 4321.00, DATE '2026-04-01', 'CONFIRMED')",
                debt);
        backfillTerms();
        return debt;
    }

    /** A row in a second household, written around the application. */
    private UUID otherHouseholdsRow() {
        UUID owner = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'edsger-elsewhere@example.com',"
                                            + " 'Edsger')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, 'Elsewhere', 'USD')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                        });
        jdbc.update(
                "INSERT INTO debt_planned_extras (id, household_id, month, amount)"
                        + " VALUES (?, ?, DATE '2026-12-01', 99.00)",
                row,
                household);
        return row;
    }

    // ------------------------------------------------------------- the cap on a write (#128)

    @Test
    void a_debts_row_over_what_the_plan_says_it_owes_is_refused_with_the_most_it_can_be() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        BigDecimal maximum = limit(owner, "2026-12", seed.visa(), null);
        assertThat(maximum).isPositive();

        ApiResponse over =
                plan(
                        owner,
                        seed.visa(),
                        "2026-12",
                        maximum.add(new BigDecimal("0.01")).toString(),
                        null);

        assertThat(over.status()).as(over.body()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("planned-extra-over-balance");
        JsonNode params = json(over).get("params");
        assertThat(new BigDecimal(params.get("maximum").asString())).isEqualByComparingTo(maximum);
        assertThat(params.get("month").asString()).isEqualTo("2026-12");
        assertThat(params.get("field").asString()).isEqualTo("amount");
        assertThat(json(owner.get(BASE)).get("content")).as("nothing was written").isEmpty();

        ApiResponse exactly = plan(owner, seed.visa(), "2026-12", maximum.toString(), null);
        assertThat(exactly.status()).as(exactly.body()).isEqualTo(201);
        assertThat(decimal(months(owner, seed.visa()).get("2026-12").get("closingBalance")))
                .as("exactly the maximum clears the Visa in December, with nothing overpaid")
                .isEqualByComparingTo("0");
        assertThat(months(owner, seed.car()).get("2026-12").get("plannedExtra").isNull())
                .as("so nothing rolled on to the next rung")
                .isTrue();
    }

    @Test
    void the_current_month_is_capped_at_the_balance_today() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();

        BigDecimal maximum = limit(owner, "2026-08", seed.visa(), null);
        assertThat(maximum).isPositive().isLessThan(new BigDecimal("6180.00"));
        assertThat(
                        plan(
                                        owner,
                                        seed.visa(),
                                        "2026-08",
                                        maximum.add(new BigDecimal("0.01")).toString(),
                                        null)
                                .status())
                .isEqualTo(422);
        assertThat(plan(owner, seed.visa(), "2026-08", maximum.toString(), null).status())
                .isEqualTo(201);
    }

    @Test
    void a_month_after_the_plan_clears_the_debt_has_a_maximum_of_zero_and_refuses_any_row() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode visa =
                rung(
                        json(owner.get("/api/debt-plan")).get("currencies").get(0).get("selected"),
                        "Visa");
        String payoff = visa.get("payoffMonth").asString();
        String after = java.time.YearMonth.parse(payoff).plusMonths(1).toString();

        assertThat(limit(owner, after, seed.visa(), null)).isEqualByComparingTo("0");
        ApiResponse refused = plan(owner, seed.visa(), after, "1.00", null);

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-over-balance");
        assertThat(new BigDecimal(json(refused).get("params").get("maximum").asString()))
                .isEqualByComparingTo("0");
        assertThat(limit(owner, payoff, seed.visa(), null))
                .as("in its payoff month the plan's payment is at most what is owed")
                .isNotNegative();
    }

    @Test
    void an_edit_is_checked_without_the_row_itself_and_with_the_others() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID mine = id(plan(owner, seed.visa(), "2026-12", "100.00", null));
        BigDecimal maximum = limit(owner, "2026-12", seed.visa(), mine);

        String atMost = maximum.toString();
        ApiResponse fits =
                owner.patch(BASE + "/" + mine, "{\"amount\":\"" + atMost + "\",\"version\":0}");
        assertThat(fits.status()).as(fits.body()).isEqualTo(200);
        ApiResponse over =
                owner.patch(
                        BASE + "/" + mine,
                        "{\"amount\":\""
                                + maximum.add(new BigDecimal("0.01"))
                                + "\",\"version\":1}");
        assertThat(over.status()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("planned-extra-over-balance");

        // Another row, in an earlier month, lowers what the plan has left in December.
        assertThat(plan(owner, seed.visa(), "2026-09", "2000.00", null).status()).isEqualTo(201);
        assertThat(limit(owner, "2026-12", seed.visa(), mine)).isLessThan(maximum);
    }

    @Test
    void a_row_already_over_the_cap_stays_listed_and_keeps_its_note_but_cannot_grow() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        BigDecimal maximum = limit(owner, "2026-12", seed.visa(), null);
        UUID stays = id(plan(owner, seed.visa(), "2026-12", maximum.toString(), null));
        assertThat(plan(owner, seed.visa(), "2026-09", "2000.00", null).status()).isEqualTo(201);

        assertThat(json(owner.get(BASE + "?month=2026-12")).get("content")).hasSize(1);
        ApiResponse note = owner.patch(BASE + "/" + stays, "{\"note\":\"Bonus\",\"version\":0}");
        assertThat(note.status()).as(note.body()).isEqualTo(200);
        assertThat(
                        owner.patch(
                                        BASE + "/" + stays,
                                        "{\"amount\":\""
                                                + maximum.add(BigDecimal.ONE)
                                                + "\",\"version\":1}")
                                .status())
                .isEqualTo(422);
    }

    @Test
    void let_the_plan_decide_is_capped_at_what_the_rung_it_pays_that_month_owes() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();

        JsonNode pool = limits(owner, "2026-12").get(0);
        UUID target = UUID.fromString(pool.get("targetDebtId").asString());
        BigDecimal rung = limit(owner, "2026-12", target, null);
        BigDecimal sum =
                limit(owner, "2026-12", seed.visa(), null)
                        .add(limit(owner, "2026-12", seed.car(), null))
                        .add(limit(owner, "2026-12", seed.student(), null));

        assertThat(rung).isPositive().isLessThan(sum);
        assertThat(limit(owner, "2026-12", null, null)).isEqualByComparingTo(rung);
    }

    @Test
    void let_the_plan_decide_over_the_rungs_figure_is_refused_and_exactly_it_is_accepted() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        BigDecimal maximum = limit(owner, "2026-12", null, null);

        ApiResponse over =
                plan(owner, null, "2026-12", maximum.add(new BigDecimal("0.01")).toString(), null);

        assertThat(over.status()).as(over.body()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("planned-extra-over-balance");
        JsonNode params = json(over).get("params");
        assertThat(new BigDecimal(params.get("maximum").asString())).isEqualByComparingTo(maximum);
        assertThat(params.get("month").asString()).isEqualTo("2026-12");
        assertThat(params.get("field").asString()).isEqualTo("amount");
        assertThat(json(owner.get(BASE)).get("content")).as("nothing was written").isEmpty();

        ApiResponse exactly = plan(owner, null, "2026-12", maximum.toString(), null);
        assertThat(exactly.status()).as(exactly.body()).isEqualTo(201);
    }

    @Test
    void an_edit_of_a_let_the_plan_decide_amount_is_held_to_the_rungs_figure() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID mine = id(plan(owner, null, "2026-12", "100.00", null));
        BigDecimal maximum = limit(owner, "2026-12", null, mine);

        ApiResponse over =
                owner.patch(
                        BASE + "/" + mine,
                        "{\"amount\":\""
                                + maximum.add(new BigDecimal("0.01"))
                                + "\",\"version\":0}");
        assertThat(over.status()).as(over.body()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("planned-extra-over-balance");
        assertThat(new BigDecimal(json(over).get("params").get("maximum").asString()))
                .isEqualByComparingTo(maximum);

        ApiResponse fits =
                owner.patch(BASE + "/" + mine, "{\"amount\":\"" + maximum + "\",\"version\":0}");
        assertThat(fits.status()).as(fits.body()).isEqualTo(200);
    }

    @Test
    void a_month_where_no_rung_owes_caps_let_the_plan_decide_at_zero() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        String allClear =
                java.time.YearMonth.parse(
                                json(owner.get("/api/debt-plan"))
                                        .get("currencies")
                                        .get(0)
                                        .get("selected")
                                        .get("debtFreeMonth")
                                        .asString())
                        .plusMonths(1)
                        .toString();

        assertThat(limit(owner, allClear, null, null)).isEqualByComparingTo("0");
        ApiResponse refused = plan(owner, null, allClear, "0.01", null);

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("planned-extra-over-balance");
        assertThat(new BigDecimal(json(refused).get("params").get("maximum").asString()))
                .isEqualByComparingTo("0");
    }

    @Test
    void the_limits_show_how_each_maximum_is_reached_and_count_the_other_extras() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        UUID mine = id(plan(owner, seed.visa(), "2026-12", "100.00", null));

        JsonNode limits = limits(owner, "2026-12");

        for (JsonNode limit : limits) {
            JsonNode figures = limit.get("figures");
            assertThat(figures).isNotNull();
            assertThat(
                            decimal(figures.get("opening"))
                                    .add(decimal(figures.get("interest")))
                                    .subtract(decimal(figures.get("planPayment")))
                                    .subtract(decimal(figures.get("otherExtras")))
                                    .max(BigDecimal.ZERO))
                    .isEqualByComparingTo(decimal(limit.get("maximum")));
        }
        JsonNode visa = entry(limits, seed.visa());
        assertThat(decimal(visa.get("maximum"))).isPositive();
        assertThat(decimal(visa.get("figures").get("otherExtras"))).isEqualByComparingTo("100");
        assertThat(decimal(entry(limits, seed.car()).get("figures").get("otherExtras")))
                .isEqualByComparingTo("0");
        JsonNode pool = limits.get(0);
        JsonNode target = entry(limits, UUID.fromString(pool.get("targetDebtId").asString()));
        assertThat(pool.get("figures")).isEqualTo(target.get("figures"));

        // The row being edited is left out of the figures, as it is of the maximum.
        JsonNode editing =
                entry(
                        json(owner.get(BASE + "/limits?month=2026-12&excludeId=" + mine))
                                .get("limits"),
                        seed.visa());
        assertThat(decimal(editing.get("figures").get("otherExtras"))).isEqualByComparingTo("0");
    }

    @Test
    void a_month_after_the_plan_clears_a_debt_has_no_figures_for_it() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode visa =
                rung(
                        json(owner.get("/api/debt-plan")).get("currencies").get(0).get("selected"),
                        "Visa");
        String after =
                java.time.YearMonth.parse(visa.get("payoffMonth").asString())
                        .plusMonths(1)
                        .toString();

        assertThat(entry(limits(owner, after), seed.visa()).has("figures")).isFalse();
    }

    private static JsonNode entry(JsonNode limits, UUID debt) {
        for (JsonNode limit : limits) {
            if (!limit.get("debtId").isNull()
                    && limit.get("debtId").asString().equals(debt.toString())) {
                return limit;
            }
        }
        throw new AssertionError("no limit for " + debt);
    }

    @Test
    void the_limits_name_every_open_debt_and_refuse_a_past_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();

        JsonNode limits = json(owner.get(BASE + "/limits?month=2026-12"));

        assertThat(limits.get("month").asString()).isEqualTo("2026-12");
        assertThat(limits.get("limits")).hasSize(4);
        assertThat(limits.get("limits").get(0).get("debtId").isNull()).isTrue();
        assertThat(limits.get("limits").get(0).get("currency").asString()).isEqualTo("GBP");
        assertThat(owner.get(BASE + "/limits?month=2026-07").status()).isEqualTo(422);
    }

    @Test
    void let_the_plan_decide_names_the_rung_that_owes_in_its_own_month() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode selected =
                json(owner.get("/api/debt-plan")).get("currencies").get(0).get("selected");
        JsonNode first = null;
        JsonNode second = null;
        for (JsonNode rung : selected.get("rungs")) {
            if (rung.get("rung").asInt() == 1) {
                first = rung;
            } else if (rung.get("rung").asInt() == 2) {
                second = rung;
            }
        }
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        java.time.YearMonth cleared =
                java.time.YearMonth.parse(first.get("payoffMonth").asString());
        String afterTop = cleared.plusMonths(1).toString();
        String allClear =
                java.time.YearMonth.parse(selected.get("debtFreeMonth").asString())
                        .plusMonths(1)
                        .toString();

        // The month the top rung is still owing in names it; the month after names the next rung.
        JsonNode thisMonth = limits(owner, "2026-08").get(0);
        assertThat(thisMonth.get("targetName").asString()).isEqualTo(first.get("name").asString());
        assertThat(thisMonth.get("targetDebtId").asString())
                .isEqualTo(first.get("debtId").asString());
        JsonNode later = limits(owner, afterTop).get(0);
        assertThat(later.get("debtId").isNull()).isTrue();
        assertThat(later.get("targetName").asString()).isEqualTo(second.get("name").asString());
        assertThat(later.get("targetDebtId").asString()).isEqualTo(second.get("debtId").asString());
        for (JsonNode debtLimit : limits(owner, afterTop)) {
            if (!debtLimit.get("debtId").isNull()) {
                assertThat(debtLimit.has("targetName"))
                        .as("only the pool names a target")
                        .isFalse();
            }
        }
        JsonNode done = limits(owner, allClear).get(0);
        assertThat(done.has("targetName")).as("nothing owes: no target").isFalse();
        assertThat(done.has("targetDebtId")).isFalse();

        // The rows say the same: the current month's row pays the top rung, a later one the next.
        UUID current =
                UUID.fromString(plan(owner, null, "2026-08", "10.00", null).stringField("id"));
        UUID future = UUID.fromString(plan(owner, null, afterTop, "10.00", null).stringField("id"));
        assertThat(row(owner, current).get("target").get("name").asString())
                .isEqualTo(first.get("name").asString());
        assertThat(row(owner, future).get("target").get("name").asString())
                .isEqualTo(second.get("name").asString());
        assertThat(row(owner, future).get("target").get("debtId").asString())
                .isEqualTo(second.get("debtId").asString());
        JsonNode upcoming = json(owner.get("/api/debt-plan")).get("plannedExtras");
        for (JsonNode view : upcoming) {
            String expected =
                    view.get("month").asString().equals("2026-08")
                            ? first.get("name").asString()
                            : second.get("name").asString();
            assertThat(view.get("target").get("name").asString()).isEqualTo(expected);
        }
        assertThat(upcoming).hasSize(2);
    }

    @Test
    void in_the_top_rungs_payoff_month_let_the_plan_decide_is_held_to_the_next_rung() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode selected =
                json(owner.get("/api/debt-plan")).get("currencies").get(0).get("selected");
        JsonNode first = null;
        JsonNode second = null;
        for (JsonNode rung : selected.get("rungs")) {
            if (rung.get("rung").asInt() == 1) {
                first = rung;
            } else if (rung.get("rung").asInt() == 2) {
                second = rung;
            }
        }
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        UUID top = UUID.fromString(first.get("debtId").asString());
        UUID next = UUID.fromString(second.get("debtId").asString());
        String payoff = first.get("payoffMonth").asString();

        JsonNode limits = limits(owner, payoff);

        // The plan's own payments clear the top rung, while the next still owes.
        assertThat(decimal(entry(limits, top).get("maximum"))).isEqualByComparingTo("0");
        BigDecimal remainder = decimal(entry(limits, next).get("maximum"));
        assertThat(remainder).isPositive();
        JsonNode pool = limits.get(0);
        assertThat(pool.get("targetDebtId").asString()).isEqualTo(next.toString());
        assertThat(pool.get("targetName").asString()).isEqualTo(second.get("name").asString());
        assertThat(decimal(pool.get("maximum"))).isEqualByComparingTo(remainder);
        assertThat(pool.get("figures")).isEqualTo(entry(limits, next).get("figures"));

        ApiResponse over =
                plan(owner, null, payoff, remainder.add(new BigDecimal("0.01")).toString(), null);
        assertThat(over.status()).as(over.body()).isEqualTo(422);
        assertThat(over.stringField("code")).isEqualTo("planned-extra-over-balance");
        assertThat(new BigDecimal(json(over).get("params").get("maximum").asString()))
                .isEqualByComparingTo(remainder);
        ApiResponse exactly = plan(owner, null, payoff, remainder.toString(), null);
        assertThat(exactly.status()).as(exactly.body()).isEqualTo(201);
    }

    @Test
    void a_saved_let_the_plan_decide_extra_in_a_payoff_month_names_the_debt_its_money_reaches() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        JsonNode selected =
                json(owner.get("/api/debt-plan")).get("currencies").get(0).get("selected");
        JsonNode first = null;
        JsonNode second = null;
        for (JsonNode rung : selected.get("rungs")) {
            if (rung.get("rung").asInt() == 1) {
                first = rung;
            } else if (rung.get("rung").asInt() == 2) {
                second = rung;
            }
        }
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        String next = second.get("debtId").asString();
        String payoff = first.get("payoffMonth").asString();

        ApiResponse saved = plan(owner, null, payoff, "1.00", null);
        assertThat(saved.status()).as(saved.body()).isEqualTo(201);
        UUID id = UUID.fromString(json(saved).get("id").asString());

        // #146: the top rung owes at the month's start, but the plan's own payments clear it, so
        // the money rolls to the next. The saved row named the top rung; the dialog, the next.
        JsonNode editing =
                json(owner.get(BASE + "/limits?month=" + payoff + "&excludeId=" + id))
                        .get("limits")
                        .get(0);
        assertThat(editing.get("targetDebtId").asString()).isEqualTo(next);
        assertThat(json(saved).get("target").get("debtId").asString()).isEqualTo(next);
        assertThat(row(owner, id).get("target").get("debtId").asString()).isEqualTo(next);
        assertThat(row(owner, id).get("target").get("name").asString())
                .isEqualTo(second.get("name").asString());
    }

    private JsonNode limits(ApiClient client, String month) {
        return json(client.get(BASE + "/limits?month=" + month)).get("limits");
    }

    @Test
    void another_households_debt_is_a_404_and_a_viewer_writes_nothing_under_the_cap() {
        Seed seed = seedDemo();
        ApiClient owner = seed.household().owner();
        otherHouseholdsRow();
        UUID theirDebt = otherHouseholdsDebt();

        assertThat(plan(owner, theirDebt, "2026-12", "1.00", null).status()).isEqualTo(404);
        ApiClient viewer = seed.household().viewer();
        assertThat(viewer.get(BASE + "/limits?month=2026-12").status()).isEqualTo(200);
        assertThat(plan(viewer, seed.visa(), "2026-12", "999999.00", null).status()).isEqualTo(403);
    }

    private BigDecimal limit(ApiClient client, String month, UUID debt, UUID exclude) {
        JsonNode limits =
                json(
                        client.get(
                                BASE
                                        + "/limits?month="
                                        + month
                                        + (exclude == null ? "" : "&excludeId=" + exclude)));
        for (JsonNode limit : limits.get("limits")) {
            JsonNode id = limit.get("debtId");
            if (debt == null
                    ? id == null || id.isNull()
                    : !id.isNull() && id.asString().equals(debt.toString())) {
                return new BigDecimal(limit.get("maximum").asString());
            }
        }
        throw new AssertionError("no limit for " + debt);
    }
}
