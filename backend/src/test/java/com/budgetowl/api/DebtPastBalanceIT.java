package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.persistence.DebtAnchorRepository;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.service.NetWorthHistoryJob;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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
 * Old statements (docs/features/debt-plan.md, "Actual progress and the Today line", #73): the API
 * that adds, lists and removes them, what it may never change, and how the history reads them.
 *
 * <p>The clock is movable, as in {@code NetWorthHistoryIT}: the household is seeded at real time
 * and then lives on {@link #TODAY}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(DemoFixtureIT.DemoClock.class)
@CoversMoneyWrites(
        value = {"DebtPastBalanceService#add"},
        writers = {com.budgetowl.debt.service.DebtPastBalanceService.class})
class DebtPastBalanceIT extends ApiTestBase {

    private static final Instant TODAY = Instant.parse("2026-08-20T12:00:00Z");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private DemoFixtureIT.SettableClock clock;
    @Autowired private NetWorthHistoryJob job;
    @Autowired private NetWorthDirtyRepository dirty;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DebtAnchorRepository anchorRows;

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

    // --------------------------------------------------------------------------------- the API

    @Test
    void adds_lists_and_removes_an_old_statement() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();

        ApiResponse added = addPastBalance(owner, seed.debt(), "2026-07-25", "600.00");

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.header("Location")).hasValue("/api/debts/" + seed.debt() + "/balances");
        assertThat(added.stringField("date")).isEqualTo("2026-07-25");
        assertThat(new BigDecimal(added.stringField("balance"))).isEqualByComparingTo("600");
        assertThat(added.stringField("source")).isEqualTo("PAST_STATEMENT");
        assertThat(JSON.readTree(added.body()).get("removable").asBoolean()).isTrue();
        UUID id = UUID.fromString(added.stringField("id"));

        JsonNode listed =
                JSON.readTree(owner.get("/api/debts/" + seed.debt() + "/balances").body());
        assertThat(listed.get("totalElements").asLong()).isEqualTo(2L);
        JsonNode newest = listed.get("content").get(0);
        JsonNode oldest = listed.get("content").get(1);
        assertThat(newest.get("date").asString()).as("newest date first").isEqualTo("2026-08-10");
        assertThat(newest.get("removable").asBoolean())
                .as("the balance the debt was created with is not removable")
                .isFalse();
        assertThat(oldest.get("id").asString()).isEqualTo(id.toString());
        assertThat(oldest.get("source").asString()).isEqualTo("PAST_STATEMENT");
        assertThat(oldest.get("removable").asBoolean()).isTrue();

        ApiResponse removed = owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + id);

        assertThat(removed.status()).isEqualTo(204);
        assertThat(
                        JSON.readTree(owner.get("/api/debts/" + seed.debt() + "/balances").body())
                                .get("totalElements")
                                .asLong())
                .isEqualTo(1L);
    }

    @Test
    void it_never_changes_the_debts_current_balance_the_debts_list_or_the_plan() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        String debtsBefore = owner.get("/api/debts").body();
        String planBefore = owner.get("/api/debt-plan").body();
        String detailBefore = owner.get("/api/debts/" + seed.debt()).body();
        List<Map<String, Object>> rowBefore = debtRows();
        long paymentsBefore = count("debt_payments");
        long snapshotsBefore = count("payoff_plan_snapshots");

        ApiResponse added = addPastBalance(owner, seed.debt(), "2026-07-25", "9999.00");
        assertThat(added.status()).isEqualTo(201);
        UUID id = UUID.fromString(added.stringField("id"));

        assertThat(owner.get("/api/debts").body()).isEqualTo(debtsBefore);
        assertThat(owner.get("/api/debt-plan").body()).isEqualTo(planBefore);
        assertThat(owner.get("/api/debts/" + seed.debt()).body()).isEqualTo(detailBefore);
        assertThat(debtRows()).as("not the anchor, not the version").isEqualTo(rowBefore);
        assertThat(count("debt_payments")).isEqualTo(paymentsBefore);
        assertThat(count("payoff_plan_snapshots")).isEqualTo(snapshotsBefore);

        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + id).status())
                .isEqualTo(204);

        assertThat(owner.get("/api/debts").body()).isEqualTo(debtsBefore);
        assertThat(owner.get("/api/debt-plan").body()).isEqualTo(planBefore);
        assertThat(debtRows()).isEqualTo(rowBefore);
    }

    @Test
    void a_member_adds_one_on_either_transport_and_a_viewer_never_does() {
        Seed seed = seed();
        ApiClient ownerPhone = seed.ownerPhone();
        ApiResponse onTheWeb =
                addPastBalance(seed.household().member(), seed.debt(), "2026-07-01", "700");
        ApiResponse onThePhone = addPastBalance(ownerPhone, seed.debt(), "2026-06-01", "800");
        UUID kept = UUID.fromString(onTheWeb.stringField("id"));

        ApiResponse viewerAdds =
                addPastBalance(seed.household().viewer(), seed.debt(), "2026-05-01", "900");
        ApiResponse viewerPhoneAdds =
                addPastBalance(seed.viewerPhone(), seed.debt(), "2026-05-01", "900");
        ApiResponse viewerRemoves =
                seed.household()
                        .viewer()
                        .delete("/api/debts/" + seed.debt() + "/past-balances/" + kept);
        ApiResponse viewerPhoneRemoves =
                seed.viewerPhone().delete("/api/debts/" + seed.debt() + "/past-balances/" + kept);

        assertThat(onTheWeb.status()).isEqualTo(201);
        assertThat(onThePhone.status()).isEqualTo(201);
        for (ApiResponse refused :
                List.of(viewerAdds, viewerPhoneAdds, viewerRemoves, viewerPhoneRemoves)) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(403);
            assertThat(refused.stringField("code")).isEqualTo("read-only-role");
        }
        assertThat(pastStatements(seed.debt())).as("the viewer wrote nothing").isEqualTo(2L);
        // A viewer reads, on either transport.
        assertThat(
                        seed.household()
                                .viewer()
                                .get("/api/debts/" + seed.debt() + "/balances")
                                .status())
                .isEqualTo(200);
        assertThat(seed.viewerPhone().get("/api/debts/" + seed.debt() + "/balances").status())
                .isEqualTo(200);
    }

    @Test
    void nobody_anonymous_and_no_session_without_its_csrf_token_writes() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        String body = "{\"date\":\"2026-07-25\",\"balance\":\"600.00\"}";

        ApiResponse anonymous =
                browser().post("/api/debts/" + seed.debt() + "/past-balances", body);
        ApiResponse anonymousList = anonymous().get("/api/debts/" + seed.debt() + "/balances");
        ApiResponse noToken =
                owner.withoutCsrfToken().post("/api/debts/" + seed.debt() + "/past-balances", body);

        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymousList.status()).isEqualTo(401);
        assertThat(noToken.status()).isEqualTo(403);
        assertThat(pastStatements(seed.debt())).isZero();
    }

    @Test
    void another_households_debt_and_an_id_that_is_nobodys_are_a_404() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        UUID theirs = seedAnotherHousehold();
        UUID theirDebt = theirDebt(theirs);
        UUID theirOldStatement = theirOldStatement(theirs, theirDebt);
        UUID noDebt = UUID.randomUUID();

        for (UUID debt : List.of(theirDebt, noDebt)) {
            assertThat(addPastBalance(owner, debt, "2026-03-01", "100.00").status())
                    .as("add to %s", debt)
                    .isEqualTo(404);
            assertThat(owner.get("/api/debts/" + debt + "/balances").status()).isEqualTo(404);
            assertThat(
                            owner.delete(
                                            "/api/debts/"
                                                    + debt
                                                    + "/past-balances/"
                                                    + theirOldStatement)
                                    .status())
                    .isEqualTo(404);
        }
        // Their balance, named through our own debt, is no more reachable.
        assertThat(
                        owner.delete(
                                        "/api/debts/"
                                                + seed.debt()
                                                + "/past-balances/"
                                                + theirOldStatement)
                                .status())
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_anchors WHERE id = ?",
                                Long.class,
                                theirOldStatement))
                .as("theirs is still there")
                .isEqualTo(1L);
        assertThat(dirty.findAll()).as("nothing was marked for anyone").isEmpty();
        assertThat(owner.get("/api/debts/" + seed.debt() + "/balances").body())
                .doesNotContain(theirOldStatement.toString());
    }

    @Test
    void the_date_must_be_before_the_current_balance_date_and_within_1900_and_today() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        job.rebuildStale();

        for (String refused :
                List.of("2026-08-10", "2026-08-11", "2999-01-01", "1899-12-31", "0001-01-01")) {
            ApiResponse response = addPastBalance(owner, seed.debt(), refused, "100.00");
            assertThat(response.status())
                    .as("date %s: %s", refused, response.body())
                    .isEqualTo(400);
            assertThat(response.stringField("code")).isEqualTo("validation-failed");
            assertThat(response.body()).contains("\"field\":\"date\"");
        }
        ApiResponse missing =
                owner.post(
                        "/api/debts/" + seed.debt() + "/past-balances", "{\"balance\":\"100.00\"}");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("\"field\":\"date\"");
        assertThat(pastStatements(seed.debt())).isZero();
        assertThat(dirty.findAll()).as("a refused write marks nothing").isEmpty();

        // The edges: the day before the current balance, and the first day of 1900.
        assertThat(addPastBalance(owner, seed.debt(), "2026-08-09", "100.00").status())
                .isEqualTo(201);
        assertThat(addPastBalance(owner, seed.debt(), "1900-01-01", "100.00").status())
                .isEqualTo(201);
    }

    @Test
    void the_balance_follows_the_confirmation_rules_a_decimal_string_not_negative() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();

        for (String refused : List.of("-1.00", "abc", "1.23456", "", "1e3", "1,5")) {
            ApiResponse response = addPastBalance(owner, seed.debt(), "2026-07-25", refused);
            assertThat(response.status()).as("balance '%s'", refused).isEqualTo(400);
            assertThat(response.body()).contains("\"field\":\"balance\"");
        }
        ApiResponse number =
                owner.post(
                        "/api/debts/" + seed.debt() + "/past-balances",
                        "{\"date\":\"2026-07-25\",\"balance\":600.00}");
        ApiResponse absent =
                owner.post(
                        "/api/debts/" + seed.debt() + "/past-balances",
                        "{\"date\":\"2026-07-25\"}");
        ApiResponse unknownField =
                owner.post(
                        "/api/debts/" + seed.debt() + "/past-balances",
                        "{\"date\":\"2026-07-25\",\"balance\":\"1.00\",\"source\":\"CONFIRMED\"}");

        assertThat(number.status()).as("a JSON number is not an amount").isEqualTo(400);
        assertThat(absent.status()).isEqualTo(400);
        assertThat(unknownField.status()).as("no way to name the source").isEqualTo(400);
        assertThat(pastStatements(seed.debt())).isZero();
        // Zero is a statement: it was paid off then.
        assertThat(addPastBalance(owner, seed.debt(), "2026-07-25", "0").status()).isEqualTo(201);
    }

    @Test
    void every_kept_balance_but_the_current_one_is_removable() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        // A statement confirmed after the debt was created: it is now the current balance, and the
        // one the debt was created with is a replaced one (#74).
        assertThat(
                        owner.post(
                                        "/api/debts/" + seed.debt() + "/balance",
                                        "{\"balance\":\"900.00\",\"balanceDate\":\"2026-08-15\"}")
                                .status())
                .isEqualTo(200);
        UUID old =
                UUID.fromString(
                        addPastBalance(owner, seed.debt(), "2026-07-25", "600.00")
                                .stringField("id"));
        JsonNode content =
                JSON.readTree(owner.get("/api/debts/" + seed.debt() + "/balances").body())
                        .get("content");
        assertThat(content).hasSize(3);
        UUID current = null;
        UUID created = null;
        for (JsonNode kept : content) {
            UUID id = UUID.fromString(kept.get("id").asString());
            if (kept.get("date").asString().equals("2026-08-15")) {
                current = id;
                assertThat(kept.get("removable").asBoolean()).as("the current balance").isFalse();
            } else {
                assertThat(kept.get("removable").asBoolean()).as(kept.toString()).isTrue();
                if (kept.get("date").asString().equals("2026-08-10")) {
                    created = id;
                }
            }
        }
        assertThat(current).isNotNull();
        assertThat(created).isNotNull();

        ApiResponse refused =
                owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + current);
        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(
                        seed.household()
                                .viewer()
                                .delete("/api/debts/" + seed.debt() + "/past-balances/" + created)
                                .status())
                .as("a viewer removes nothing")
                .isEqualTo(403);
        assertThat(
                        owner.delete(
                                        "/api/debts/"
                                                + seed.debt()
                                                + "/past-balances/"
                                                + UUID.randomUUID())
                                .status())
                .isEqualTo(404);
        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + old).status())
                .isEqualTo(204);
        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + old).status())
                .as("removing it twice")
                .isEqualTo(404);
        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + created).status())
                .isEqualTo(204);
        assertThat(count("debt_anchors")).as("only the current balance is kept").isEqualTo(1L);
        // Today's balance is the confirmation's, as it was.
        JsonNode debt = JSON.readTree(owner.get("/api/debts/" + seed.debt()).body());
        assertThat(debt.toString()).contains("2026-08-15");
    }

    @Test
    void a_debt_keeping_only_old_statements_can_remove_one_and_never_a_confirmed_one() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        UUID old =
                UUID.fromString(
                        addPastBalance(owner, seed.debt(), "2026-07-25", "600.00")
                                .stringField("id"));
        UUID confirmed =
                jdbc.queryForObject(
                        "SELECT id FROM debt_anchors WHERE debt_id = ? AND source <> ?",
                        UUID.class,
                        seed.debt(),
                        DebtAnchorRepository.PAST_STATEMENT);

        // With no current anchor named, the SQL itself removes only an old statement (#74 review).
        assertThat(anchorRows.deleteSuperseded(seed.householdId(), seed.debt(), confirmed, null))
                .isEmpty();
        assertThat(count("debt_anchors")).isEqualTo(2L);

        // A debt that keeps only old statements (its own balance's row gone, as no release writes
        // it but a hand-edited database could): the old statement can still be removed.
        jdbc.update("DELETE FROM debt_anchors WHERE id = ?", confirmed);
        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + old).status())
                .isEqualTo(204);
        assertThat(count("debt_anchors")).isZero();
    }

    @Test
    void a_mistyped_creating_date_stops_being_read_once_it_is_removed() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        // The only debt, so it alone sets where the history starts.
        assertThat(owner.delete("/api/debts/" + seed.debt()).status()).isEqualTo(204);
        // Typed 2025 for 2026: the history would say the loan was owed for a year it was not.
        UUID typo = createDebt(owner, "Car", "2025-08-12");
        assertThat(
                        owner.post(
                                        "/api/debts/" + typo + "/balance",
                                        "{\"balance\":\"700.00\",\"balanceDate\":\"2026-08-12\"}")
                                .status())
                .isEqualTo(200);
        job.rebuildStale();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM net_worth_starts WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2025-08-12"));
        UUID mistyped = null;
        for (JsonNode kept :
                JSON.readTree(owner.get("/api/debts/" + typo + "/balances").body())
                        .get("content")) {
            if (kept.get("date").asString().equals("2025-08-12")) {
                mistyped = UUID.fromString(kept.get("id").asString());
            }
        }
        assertThat(mistyped).isNotNull();

        assertThat(owner.delete("/api/debts/" + typo + "/past-balances/" + mistyped).status())
                .isEqualTo(204);
        job.rebuildStale();

        // #74: the history starts where the true balance does, and reads no day before it.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM net_worth_starts WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2026-08-12"));
        assertThat(netWorthDebtsByDay(seed.householdId()).keySet())
                .allSatisfy(day -> assertThat(day).isAfterOrEqualTo(LocalDate.parse("2026-08-12")));
    }

    @Test
    void a_debt_has_at_most_so_many_old_statements() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        jdbc.update(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " SELECT ?, ?, DATE '2000-01-01' + n, 1.00, 'PAST_STATEMENT'"
                        + " FROM generate_series(1, 240) AS n",
                seed.householdId(),
                seed.debt());

        ApiResponse refused = addPastBalance(owner, seed.debt(), "2026-07-25", "600.00");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("past-balance-limit-reached");
        assertThat(pastStatements(seed.debt())).isEqualTo(240L);
    }

    @Test
    void a_debt_read_from_its_card_has_no_balance_of_its_own_to_go_back_from() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        ApiResponse card =
                owner.post(
                        "/api/accounts",
                        "{\"name\":\"Travel\",\"type\":\"CREDIT_CARD\",\"currency\":\"USD\","
                                + "\"openingBalance\":\"-300.00\"}");
        ApiResponse debt =
                owner.post(
                        "/api/accounts/" + card.stringField("id") + "/debt",
                        "{\"minimumPayment\":\"25\",\"apr\":\"20\"}");
        assertThat(debt.status()).isEqualTo(201);
        String cardDebt = JSON.readTree(debt.body()).get("debt").get("id").asString();

        ApiResponse refused =
                addPastBalance(owner, UUID.fromString(cardDebt), "2026-03-01", "100.00");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("debt-balance-from-account");
    }

    // ----------------------------------------------------------------------------- the marks

    @Test
    void adding_and_removing_mark_the_history_stale_from_the_statements_own_day() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        job.rebuildStale();
        assertThat(dirty.findAll()).isEmpty();

        UUID id =
                UUID.fromString(
                        addPastBalance(owner, seed.debt(), "2026-07-25", "600.00")
                                .stringField("id"));

        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark -> {
                            assertThat(mark.householdId()).isEqualTo(seed.householdId());
                            assertThat(mark.fromDay()).isEqualTo(LocalDate.parse("2026-07-25"));
                        });
        job.rebuildStale();
        assertThat(dirty.findAll()).isEmpty();

        owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + id);

        assertThat(dirty.findAll())
                .singleElement()
                .satisfies(
                        mark ->
                                assertThat(mark.fromDay())
                                        .isEqualTo(LocalDate.parse("2026-07-25")));
    }

    // ------------------------------------------------------------------- the anchor in force

    @Test
    void an_old_statement_fills_the_days_before_the_current_anchor_in_both_histories() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-06-01T09:00:00Z");
        job.rebuildStale();
        Map<LocalDate, BigDecimal> debtsBefore = netWorthDebtsByDay(seed.householdId());
        Map<LocalDate, BigDecimal> planBefore = planByDay(seed.householdId());
        assertThat(debtsBefore.keySet().iterator().next())
                .as("history starts at the only anchor")
                .isEqualTo(LocalDate.parse("2026-08-10"));

        addPastBalance(owner, seed.debt(), "2026-07-25", "600.00");
        job.rebuildStale();
        Map<LocalDate, BigDecimal> debtsAfter = netWorthDebtsByDay(seed.householdId());
        Map<LocalDate, BigDecimal> planAfter = planByDay(seed.householdId());

        for (String day : List.of("2026-07-25", "2026-07-28", "2026-07-31")) {
            assertThat(debtsAfter.get(LocalDate.parse(day)))
                    .as("owed %s, on the statement", day)
                    .isEqualByComparingTo("600.00");
            assertThat(planAfter.get(LocalDate.parse(day)))
                    .as("the plan's total %s", day)
                    .isEqualByComparingTo("600.00");
        }
        assertThat(debtsAfter)
                .as("nothing before the statement")
                .doesNotContainKey(LocalDate.parse("2026-07-24"));
        assertThat(planAfter).doesNotContainKey(LocalDate.parse("2026-07-24"));
        assertThat(debtsAfter.keySet().iterator().next()).isEqualTo(LocalDate.parse("2026-07-25"));
        // The days between the statement and the current balance are read from the statement.
        assertThat(debtsAfter).containsKey(LocalDate.parse("2026-08-05"));
        assertThat(planAfter).containsKey(LocalDate.parse("2026-08-05"));
        // From the current anchor on, every day is exactly what it was.
        for (LocalDate day : debtsBefore.keySet()) {
            assertThat(debtsAfter.get(day))
                    .as("net worth %s", day)
                    .isEqualByComparingTo(debtsBefore.get(day));
            assertThat(planAfter.get(day))
                    .as("plan %s", day)
                    .isEqualByComparingTo(planBefore.get(day));
        }
    }

    @Test
    void an_old_statement_dated_before_a_guess_does_not_override_a_later_confirmation() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        // The guess is the debt's creating anchor, 1000 on the 10th. Then the statement for the
        // 15th, written later. Then an old statement for the 1st, written last of all.
        assertThat(
                        owner.post(
                                        "/api/debts/" + seed.debt() + "/balance",
                                        "{\"balance\":\"800.00\",\"balanceDate\":\"2026-08-15\"}")
                                .status())
                .isEqualTo(200);
        assertThat(addPastBalance(owner, seed.debt(), "2026-08-01", "5000.00").status())
                .isEqualTo(201);
        job.rebuildStale();

        Map<LocalDate, BigDecimal> debts = netWorthDebtsByDay(seed.householdId());

        for (String day : List.of("2026-08-01", "2026-08-05", "2026-08-09")) {
            assertThat(debts.get(LocalDate.parse(day)))
                    .as("old statement in force %s", day)
                    .isEqualByComparingTo("5000.00");
        }
        for (String day : List.of("2026-08-10", "2026-08-12", "2026-08-14")) {
            assertThat(debts.get(LocalDate.parse(day)))
                    .as("the guess %s", day)
                    .isEqualByComparingTo("1000.00");
        }
        for (String day : List.of("2026-08-15", "2026-08-17", "2026-08-19")) {
            assertThat(debts.get(LocalDate.parse(day)))
                    .as("the later confirmation, not the old statement written after it, %s", day)
                    .isEqualByComparingTo("800.00");
        }
        assertThat(
                        new BigDecimal(
                                JSON.readTree(owner.get("/api/debts").body())
                                        .get("debts")
                                        .get(0)
                                        .get("balance")
                                        .asString()))
                .as("and today is still the confirmation")
                .isEqualByComparingTo("800.00");
    }

    @Test
    void removing_an_old_statement_restores_the_history_as_it_was() {
        Seed seed = seed();
        ApiClient owner = seed.household().owner();
        snapshot(seed, "2026-06-01T09:00:00Z");
        job.rebuildStale();
        Map<LocalDate, BigDecimal> debtsBefore = netWorthDebtsByDay(seed.householdId());
        Map<LocalDate, BigDecimal> planBefore = planByDay(seed.householdId());
        UUID id =
                UUID.fromString(
                        addPastBalance(owner, seed.debt(), "2026-07-25", "600.00")
                                .stringField("id"));
        job.rebuildStale();
        assertThat(netWorthDebtsByDay(seed.householdId())).hasSizeGreaterThan(debtsBefore.size());

        assertThat(owner.delete("/api/debts/" + seed.debt() + "/past-balances/" + id).status())
                .isEqualTo(204);
        job.rebuildStale();

        assertThat(netWorthDebtsByDay(seed.householdId())).isEqualTo(debtsBefore);
        assertThat(planByDay(seed.householdId())).isEqualTo(planBefore);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM net_worth_starts WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2026-08-10"));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT starts_on FROM debt_plan_starts WHERE household_id = ?",
                                LocalDate.class,
                                seed.householdId()))
                .isEqualTo(LocalDate.parse("2026-08-10"));
    }

    // ------------------------------------------------------------------------------- helpers

    private record Seed(
            Household household,
            UUID householdId,
            UUID debt,
            ApiClient ownerPhone,
            ApiClient viewerPhone) {}

    /** A household with one debt: 1000.00 on 2026-08-10, at 0%, with a minimum of 50. */
    private Seed seed() {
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
        ApiClient ownerPhone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        clock.moveTo(TODAY);

        ApiResponse created =
                owner.post(
                        "/api/debts",
                        """
                        {"name":"Loan","kind":"INSTALLMENT","type":"PERSONAL_LOAN","servicer":"Bank",
                         "balance":"1000.00","balanceDate":"2026-08-10","apr":"0.000",
                         "minimumPayment":"50.00","originalBalance":null,"billId":null}
                        """);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID debt = UUID.fromString(JSON.readTree(created.body()).get("debt").get("id").asString());
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        return new Seed(household, householdId, debt, ownerPhone, viewerPhone);
    }

    private UUID createDebt(ApiClient client, String name, String balanceDate) {
        ApiResponse created =
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"INSTALLMENT","type":"PERSONAL_LOAN","servicer":"Bank",
                         "balance":"800.00","balanceDate":"%s","apr":"0.000",
                         "minimumPayment":"50.00","originalBalance":null,"billId":null}
                        """
                                .formatted(name, balanceDate));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(JSON.readTree(created.body()).get("debt").get("id").asString());
    }

    private ApiResponse addPastBalance(ApiClient client, UUID debt, String date, String balance) {
        return client.post(
                "/api/debts/" + debt + "/past-balances",
                "{\"date\":\"%s\",\"balance\":\"%s\"}".formatted(date, balance));
    }

    private void snapshot(Seed seed, String takenAt) {
        jdbc.update(
                "INSERT INTO payoff_plan_snapshots (id, household_id, taken_at, strategy,"
                        + " monthly_amount, currency) VALUES (gen_random_uuid(), ?, ?::timestamptz,"
                        + " 'AVALANCHE', 50.00, 'USD')",
                seed.householdId(),
                takenAt);
        dirty.mark(seed.householdId(), null);
    }

    private long pastStatements(UUID debt) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM debt_anchors WHERE debt_id = ? AND source = 'PAST_STATEMENT'",
                Long.class,
                debt);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private List<Map<String, Object>> debtRows() {
        return jdbc.queryForList(
                "SELECT id, anchor_balance, anchor_date, balance_source, version, updated_at,"
                        + " paid_off_at, archived FROM debts ORDER BY id");
    }

    private Map<LocalDate, BigDecimal> netWorthDebtsByDay(UUID householdId) {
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

    private Map<LocalDate, BigDecimal> planByDay(UUID householdId) {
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
                        });
        // Written around the application, so it marked nothing; ours are not under test here.
        jdbc.update("DELETE FROM net_worth_dirty");
        return household;
    }

    private UUID theirDebt(UUID household) {
        UUID debt = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, 'Their Visa', 'CREDIT_CARD', 'CREDIT_CARD', 'USD', 20.000,"
                        + " 25.00, 4321.00, DATE '2026-04-01', 'CONFIRMED')",
                debt,
                household);
        jdbc.update(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " VALUES (?, ?, DATE '2026-04-01', 4321.00, 'CONFIRMED')",
                household,
                debt);
        return debt;
    }

    private UUID theirOldStatement(UUID household, UUID debt) {
        return jdbc.queryForObject(
                "INSERT INTO debt_anchors (household_id, debt_id, anchor_date, balance, source)"
                        + " VALUES (?, ?, DATE '2026-02-01', 100.00, 'PAST_STATEMENT') RETURNING id",
                UUID.class,
                household,
                debt);
    }
}
