package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.service.DebtPlanSweep;
import com.budgetowl.networth.service.NetWorthHistoryEngine;
import com.budgetowl.networth.service.NetWorthSweep;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Which days net worth's history and the plan's history count a removed or followed debt on
 * (ADR-0092, docs/features/debt-plan.md, "Removing a debt keeps its past"), read from the engine
 * the nightly and the on-write rebuilds run, against a real PostgreSQL. And that the writes which
 * move those days mark the history stale from the earliest of them, so the stored points are
 * rebuilt then and not only by the nightly run.
 *
 * <p>Days in the past are made by writing the dates the application stamps (when a debt left the
 * plan) around it, and by a card charge dated weeks ago, which is where a card's ledger is first
 * known.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DebtHistoryCountedDaysIT extends ApiTestBase {

    private static final Currency GBP = Currency.getInstance("GBP");

    @Autowired private NetWorthHistoryEngine engine;
    @Autowired private NetWorthDirtyRepository dirty;
    @Autowired private PlatformTransactionManager transactionManager;

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Test
    void a_removed_debt_counts_on_the_days_before_it_left_and_not_after() {
        ApiClient owner = seedHousehold().owner();
        LocalDate left = today().minusDays(20);
        UUID loan = loan(owner, "Car", "8000.00", today().minusDays(60));
        assertThat(owner.post("/api/debts/" + loan + "/archive", "").status()).isEqualTo(200);
        leftThePlanOn(loan, left);

        Read read = read(householdOf(loan));
        NetWorthSweep.DebtSeries series = read.series(loan);

        assertThat(series.counted().countsOn(left.minusDays(1))).isTrue();
        assertThat(series.counted().countsOn(left)).isFalse();
        assertThat(series.counted().countsOn(today())).isFalse();
        assertThat(read.netWorthDebts(left.minusDays(1)))
                .as("still owed the day before it left")
                .isPositive();
        assertThat(read.netWorthDebts(left)).isEqualByComparingTo("0");
        assertThat(read.plan(left.minusDays(1))).isPositive();
        assertThat(read.plan(left)).isEqualByComparingTo("0");
    }

    @Test
    void a_followed_debt_stops_at_the_cards_first_day_and_no_day_counts_both_or_neither() {
        ApiClient owner = seedHousehold().owner();
        LocalDate cardStarts = today().minusDays(30);
        UUID card = card(owner, "Store Card", "-1000.00");
        createTransaction(owner, card, cardStarts.toString(), "-10.00", null);
        UUID handKept = handKept(owner, "Store Card", "950.00", today().minusDays(60));
        UUID followed = follow(owner, handKept, card);

        Read read = read(householdOf(handKept));
        NetWorthSweep.DebtSeries old = read.series(handKept);
        NetWorthSweep.DebtSeries now = read.series(followed);

        assertThat(now.firstKnown()).as("the card's ledger").isEqualTo(cardStarts);
        assertThat(old.counted().countsOn(cardStarts.minusDays(1))).isTrue();
        assertThat(old.counted().countsOn(cardStarts))
                .as("the card-backed debt counts from here")
                .isFalse();
        for (LocalDate day = old.firstKnown(); !day.isAfter(today()); day = day.plusDays(1)) {
            boolean oldCounted = counts(old, day);
            boolean newCounted = counts(now, day);
            assertThat(oldCounted && newCounted).as("both counted on %s", day).isFalse();
            assertThat(oldCounted || newCounted).as("neither counted on %s", day).isTrue();
        }
        assertThat(read.plan(cardStarts))
                .as("the card alone, as its ledger stood")
                .isEqualByComparingTo("1010.00");
        assertThat(read.plan(cardStarts.minusDays(1)))
                .as("the hand-kept debt alone")
                .isEqualByComparingTo(read.planDebtOwed(handKept, cardStarts.minusDays(1)));
        assertThat(read.netWorthDebts(cardStarts))
                .as("the card carries what is owed on it")
                .isEqualByComparingTo("0");
    }

    @Test
    void following_marks_the_history_stale_from_the_cards_first_known_day() {
        ApiClient owner = seedHousehold().owner();
        LocalDate cardStarts = today().minusDays(45);
        UUID card = card(owner, "Store Card", "-1000.00");
        createTransaction(owner, card, cardStarts.toString(), "-10.00", null);
        UUID handKept = handKept(owner, "Store Card", "950.00", today());
        UUID household = householdOf(handKept);
        jdbc.update("DELETE FROM net_worth_dirty");

        follow(owner, handKept, card);

        assertThat(markedFrom(household))
                .as(
                        "the old debt now stops where the card starts, weeks before either debt's"
                                + " anchor")
                .isNotNull()
                .isBeforeOrEqualTo(cardStarts);
    }

    @Test
    void putting_a_debt_back_marks_the_history_stale_from_the_day_it_had_left() {
        ApiClient owner = seedHousehold().owner();
        LocalDate left = today().minusDays(40);
        UUID loan = loan(owner, "Car", "8000.00", today());
        assertThat(owner.post("/api/debts/" + loan + "/archive", "").status()).isEqualTo(200);
        leftThePlanOn(loan, left);
        jdbc.update("DELETE FROM net_worth_dirty");

        assertThat(owner.post("/api/debts/" + loan + "/unarchive", "").status()).isEqualTo(200);

        assertThat(markedFrom(householdOf(loan)))
                .as("it counts again from the day it left, before its anchor")
                .isNotNull()
                .isBeforeOrEqualTo(left);
    }

    // ------------------------------------------------------------------------------- helpers

    /** The engine's series and two sweeps' readers, built in one read-only transaction. */
    private record Read(NetWorthSweep.Inputs netWorth, DebtPlanSweep.Inputs planned) {

        NetWorthSweep.DebtSeries series(UUID debt) {
            return netWorth.debts().stream()
                    .filter(series -> series.id().equals(debt))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no series for " + debt));
        }

        BigDecimal netWorthDebts(LocalDate day) {
            return NetWorthSweep.on(netWorth, day).counted().debts().amount();
        }

        BigDecimal plan(LocalDate day) {
            return DebtPlanSweep.on(planned, day).getOrDefault(GBP, Money.zero(GBP)).amount();
        }

        BigDecimal planDebtOwed(UUID debt, LocalDate day) {
            Function<LocalDate, Money> owed =
                    planned.debts().stream()
                            .filter(one -> one.id().equals(debt))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("not in the plan's history"))
                            .balanceOn();
            return owed.apply(day).amount();
        }
    }

    private Read read(UUID household) {
        return new TransactionTemplate(transactionManager)
                .execute(
                        status -> {
                            NetWorthHistoryEngine.Loaded loaded = engine.loadBoth(household);
                            return new Read(loaded.netWorth(), loaded.plan());
                        });
    }

    private static boolean counts(NetWorthSweep.DebtSeries series, LocalDate day) {
        return series.firstKnown() != null
                && !series.firstKnown().isAfter(day)
                && series.counted().countsOn(day);
    }

    /** The day the application would have stamped had the debt been removed then. */
    private void leftThePlanOn(UUID debt, LocalDate day) {
        jdbc.update(
                "UPDATE debts SET archived_at = ? WHERE id = ?",
                day.atTime(12, 0).atOffset(ZoneOffset.UTC),
                debt);
    }

    private LocalDate markedFrom(UUID household) {
        return dirty.findAll().stream()
                .filter(mark -> mark.householdId().equals(household))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the history was not marked stale"))
                .fromDay();
    }

    private UUID householdOf(UUID debt) {
        return jdbc.queryForObject("SELECT household_id FROM debts WHERE id = ?", UUID.class, debt);
    }

    private static UUID follow(ApiClient client, UUID debt, UUID account) {
        long version = client.get("/api/debts/" + debt).numberField("version");
        ApiResponse followed =
                client.post(
                        "/api/debts/" + debt + "/follow-card",
                        "{\"accountId\":\"%s\",\"version\":%d}".formatted(account, version));
        if (followed.status() != 201) {
            throw new AssertionError("could not follow the card: " + followed.body());
        }
        return UUID.fromString(followed.stringField("id"));
    }

    private static UUID loan(ApiClient client, String name, String balance, LocalDate on) {
        return created(
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"INSTALLMENT","type":"CAR_LOAN","balance":"%s",
                         "balanceDate":"%s","apr":"6","minimumPayment":"250.00"}
                        """
                                .formatted(name, balance, on)));
    }

    private static UUID handKept(ApiClient client, String name, String balance, LocalDate on) {
        return created(
                client.post(
                        "/api/debts",
                        """
                        {"name":"%s","kind":"CREDIT_CARD","type":"CREDIT_CARD","balance":"%s",
                         "balanceDate":"%s","apr":"24.99","minimumPayment":"96.00"}
                        """
                                .formatted(name, balance, on)));
    }

    private static UUID card(ApiClient client, String name, String opening) {
        return created(
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CREDIT_CARD","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, opening)));
    }

    private static UUID created(ApiResponse response) {
        if (response.status() != 201) {
            throw new AssertionError("could not create it: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }
}
