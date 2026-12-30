package com.budgetowl.networth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.networth.service.NetWorthSweep.AccountSeries;
import com.budgetowl.networth.service.NetWorthSweep.AssetSeries;
import com.budgetowl.networth.service.NetWorthSweep.Day;
import com.budgetowl.networth.service.NetWorthSweep.DebtSeries;
import com.budgetowl.networth.service.NetWorthSweep.Inputs;
import com.budgetowl.networth.service.NetWorthSweep.Start;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The sweep with no database and no Spring: what each day's figure is, where history starts, and
 * the household-level rules it shares with today's net worth.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NetWorthSweepTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    private static LocalDate d(String iso) {
        return LocalDate.parse(iso);
    }

    private static BigDecimal n(String amount) {
        return new BigDecimal(amount);
    }

    private static Money usd(String amount) {
        return Money.of(n(amount), USD);
    }

    /** Running totals at the end of each day that has transactions. */
    private static TreeMap<LocalDate, BigDecimal> running(String... dayAndTotal) {
        TreeMap<LocalDate, BigDecimal> totals = new TreeMap<>();
        for (int i = 0; i < dayAndTotal.length; i += 2) {
            totals.put(d(dayAndTotal[i]), n(dayAndTotal[i + 1]));
        }
        return totals;
    }

    private static AccountSeries account(
            String name,
            AccountType type,
            String opening,
            String firstKnown,
            boolean held,
            TreeMap<LocalDate, BigDecimal> cumulative) {
        return new AccountSeries(
                UUID.randomUUID(), name, type, USD, n(opening), d(firstKnown), held, cumulative);
    }

    private static DebtSeries debt(
            String name,
            String firstKnown,
            String settledOn,
            boolean held,
            Function<LocalDate, Money> balanceOn) {
        return new DebtSeries(
                UUID.randomUUID(),
                name,
                DebtType.CAR_LOAN,
                USD,
                null,
                null,
                firstKnown == null ? null : d(firstKnown),
                settledOn == null ? null : d(settledOn),
                held,
                balanceOn);
    }

    private static AssetSeries asset(
            String name, String firstKnown, Function<LocalDate, Money> valueOn) {
        return new AssetSeries(
                UUID.randomUUID(),
                name,
                AssetKind.VEHICLE,
                firstKnown == null ? null : d(firstKnown),
                true,
                valueOn);
    }

    private static Inputs inputs(
            List<AccountSeries> accounts, List<DebtSeries> debts, List<AssetSeries> assets) {
        return new Inputs(USD, accounts, debts, assets);
    }

    @Test
    void a_debt_removed_from_the_plan_counts_on_the_days_before_it_left_and_not_after() {
        DebtSeries removed =
                new DebtSeries(
                        UUID.randomUUID(),
                        "Store Card",
                        DebtType.CREDIT_CARD,
                        USD,
                        null,
                        null,
                        d("2026-01-01"),
                        null,
                        false,
                        day -> usd("4790.00"),
                        false,
                        CountedDays.until(d("2026-03-15")));
        Inputs inputs = inputs(List.of(), List.of(removed), List.of());

        assertThat(NetWorthSweep.on(inputs, d("2026-03-14")).counted().debts().amount())
                .as("the day before it left: still owed then")
                .isEqualByComparingTo("4790.00");
        assertThat(NetWorthSweep.on(inputs, d("2026-03-15")).counted().debts().amount())
                .as("from the day it left, or the day a card took it over")
                .isEqualByComparingTo("0");
    }

    @Test
    void an_account_is_its_opening_balance_plus_every_transaction_on_or_before_the_day() {
        AccountSeries checking =
                account(
                        "Checking",
                        AccountType.CHECKING,
                        "100.00",
                        "2026-01-01",
                        true,
                        running("2026-01-10", "50.00", "2026-01-20", "25.00"));
        Inputs inputs = inputs(List.of(checking), List.of(), List.of());

        assertThat(NetWorthSweep.on(inputs, d("2026-01-09")).counted().accounts().amount())
                .isEqualByComparingTo("100.00");
        assertThat(NetWorthSweep.on(inputs, d("2026-01-10")).counted().accounts().amount())
                .isEqualByComparingTo("150.00");
        assertThat(NetWorthSweep.on(inputs, d("2026-02-01")).counted().accounts().amount())
                .isEqualByComparingTo("125.00");
    }

    @Test
    void a_transaction_dated_in_the_future_never_moves_an_earlier_day() {
        AccountSeries checking =
                account(
                        "Checking",
                        AccountType.CHECKING,
                        "100.00",
                        "2026-01-01",
                        true,
                        running("2027-01-01", "900.00"));
        Inputs inputs = inputs(List.of(checking), List.of(), List.of());

        assertThat(NetWorthSweep.on(inputs, d("2026-06-01")).counted().netWorth().amount())
                .isEqualByComparingTo("100.00");
    }

    @Test
    void history_starts_on_the_latest_first_known_day_among_what_is_held() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "0",
                                        "2025-01-01",
                                        true,
                                        running())),
                        List.of(debt("Mortgage", "2025-03-10", null, true, day -> usd("1000.00"))),
                        List.of(asset("Car", "2025-02-01", day -> usd("500.00"))));

        Start start = NetWorthSweep.start(inputs);

        assertThat(start.day()).isEqualTo(d("2025-03-10"));
        assertThat(start.part()).isEqualTo(Part.DEBT);
        assertThat(start.name()).isEqualTo("Mortgage");
    }

    @Test
    void a_debt_no_longer_held_does_not_move_the_start_but_still_counts_before_it_was_paid() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "0",
                                        "2025-01-01",
                                        true,
                                        running())),
                        List.of(
                                debt(
                                        "Paid off",
                                        "2025-06-01",
                                        "2025-08-01",
                                        false,
                                        day -> usd("300.00"))),
                        List.of());

        assertThat(NetWorthSweep.start(inputs).day()).isEqualTo(d("2025-01-01"));
        assertThat(NetWorthSweep.on(inputs, d("2025-05-31")).counted().debts().amount())
                .isEqualByComparingTo("0");
        assertThat(NetWorthSweep.on(inputs, d("2025-07-31")).counted().debts().amount())
                .isEqualByComparingTo("300.00");
        assertThat(NetWorthSweep.on(inputs, d("2025-08-01")).counted().debts().amount())
                .isEqualByComparingTo("0");
    }

    @Test
    void a_debt_anchored_recently_moves_the_start_and_nothing_is_shown_before_it() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "1000.00",
                                        "2025-01-01",
                                        true,
                                        running())),
                        List.of(debt("Loan", "2025-03-03", null, true, day -> usd("200.00"))),
                        List.of());

        List<Day> days = NetWorthSweep.sweep(inputs, d("2025-03-01"), d("2025-03-05"));

        assertThat(days)
                .extracting(Day::day)
                .containsExactly(d("2025-03-03"), d("2025-03-04"), d("2025-03-05"));
        assertThat(days.getFirst().counted().netWorth().amount()).isEqualByComparingTo("800.00");
    }

    @Test
    void a_held_asset_with_no_value_yet_leaves_no_day_rebuildable() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "0",
                                        "2025-01-01",
                                        true,
                                        running())),
                        List.of(),
                        List.of(asset("Gold", null, day -> null)));

        assertThat(NetWorthSweep.start(inputs).day()).isNull();
        assertThat(NetWorthSweep.sweep(inputs, d("2025-01-01"), d("2025-02-01"))).isEmpty();
    }

    @Test
    void an_archived_account_still_counts_on_the_days_after_it_started() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Old",
                                        AccountType.SAVINGS,
                                        "700.00",
                                        "2025-02-01",
                                        false,
                                        running()),
                                account(
                                        "Current",
                                        AccountType.CHECKING,
                                        "0",
                                        "2025-04-01",
                                        true,
                                        running())),
                        List.of(),
                        List.of());

        assertThat(NetWorthSweep.start(inputs).day()).isEqualTo(d("2025-04-01"));
        assertThat(NetWorthSweep.on(inputs, d("2025-03-01")).counted().accounts().amount())
                .isEqualByComparingTo("700.00");
    }

    @Test
    void a_card_in_the_plan_is_read_from_the_account_and_counted_once() {
        UUID cardId = UUID.randomUUID();
        AccountSeries card =
                new AccountSeries(
                        cardId,
                        "Card",
                        AccountType.CREDIT_CARD,
                        USD,
                        n("0"),
                        d("2025-01-01"),
                        true,
                        running("2025-01-05", "-318.44"));
        DebtSeries cardDebt =
                new DebtSeries(
                        UUID.randomUUID(),
                        "Card",
                        DebtType.CREDIT_CARD,
                        USD,
                        cardId,
                        cardId,
                        d("2025-01-01"),
                        null,
                        false,
                        null);
        Inputs inputs = inputs(List.of(card), List.of(cardDebt), List.of());

        Day day = NetWorthSweep.on(inputs, d("2025-02-01"));

        assertThat(day.counted().accounts().amount()).isEqualByComparingTo("-318.44");
        assertThat(day.counted().debts().amount()).isEqualByComparingTo("0");
        assertThat(day.counted().netWorth().amount()).isEqualByComparingTo("-318.44");
    }

    /**
     * A debt that reads its balance from its account is carried by it, whatever the account's type
     * (#176 review, L5): a debt merely "held at" checking is still owed ({@code
     * NetWorthRulesTest}).
     */
    @Test
    void a_debt_held_at_an_account_that_counts_is_counted_through_the_account() {
        AccountSeries account =
                account(
                        "Loan account",
                        AccountType.CHECKING,
                        "-900.00",
                        "2025-01-01",
                        true,
                        running());
        DebtSeries heldThere =
                new DebtSeries(
                        UUID.randomUUID(),
                        "Loan",
                        DebtType.PERSONAL_LOAN,
                        USD,
                        account.id(),
                        null,
                        d("2025-01-01"),
                        null,
                        false,
                        day -> usd("900.00"),
                        true);
        Inputs inputs = inputs(List.of(account), List.of(heldThere), List.of());

        assertThat(NetWorthSweep.on(inputs, d("2025-02-01")).counted().netWorth().amount())
                .isEqualByComparingTo("-900.00");
    }

    @Test
    void another_currency_is_left_out_of_every_total() {
        AccountSeries euros =
                new AccountSeries(
                        UUID.randomUUID(),
                        "Berlin",
                        AccountType.SAVINGS,
                        EUR,
                        n("1200.00"),
                        d("2025-01-01"),
                        false,
                        running());
        AccountSeries dollars =
                account("Checking", AccountType.CHECKING, "50.00", "2025-01-01", true, running());
        Inputs inputs = inputs(List.of(euros, dollars), List.of(), List.of());

        assertThat(NetWorthSweep.on(inputs, d("2025-02-01")).counted().netWorth().amount())
                .isEqualByComparingTo("50.00");
        assertThat(NetWorthSweep.start(inputs).day()).isEqualTo(d("2025-01-01"));
    }

    @Test
    void the_breakdown_is_by_kind_account_type_and_debt_type() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "100.00",
                                        "2025-01-01",
                                        true,
                                        running()),
                                account(
                                        "Savings",
                                        AccountType.SAVINGS,
                                        "400.00",
                                        "2025-01-01",
                                        true,
                                        running())),
                        List.of(debt("Loan", "2025-01-01", null, true, day -> usd("250.00"))),
                        List.of(asset("Car", "2025-01-01", day -> usd("1000.00"))));

        Day day = NetWorthSweep.on(inputs, d("2025-02-01"));

        assertThat(day.counted().netWorth().amount()).isEqualByComparingTo("1250.00");
        assertThat(day.parts())
                .extracting(NetWorthSweep.PartAmount::part, NetWorthSweep.PartAmount::type)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(Part.ASSET, "VEHICLE"),
                        org.assertj.core.groups.Tuple.tuple(Part.ACCOUNT, "CHECKING"),
                        org.assertj.core.groups.Tuple.tuple(Part.ACCOUNT, "SAVINGS"),
                        org.assertj.core.groups.Tuple.tuple(Part.DEBT, "CAR_LOAN"));
    }

    @Test
    void history_never_starts_before_1900() {
        Inputs inputs =
                inputs(
                        List.of(
                                account(
                                        "Checking",
                                        AccountType.CHECKING,
                                        "0",
                                        "0001-01-01",
                                        true,
                                        running())),
                        List.of(),
                        List.of());

        assertThat(NetWorthSweep.start(inputs).day()).isEqualTo(d("1900-01-01"));
        assertThat(NetWorthSweep.sweep(inputs, d("0001-01-01"), d("1900-01-03")))
                .extracting(Day::day)
                .containsExactly(d("1900-01-01"), d("1900-01-02"), d("1900-01-03"));
    }
}
