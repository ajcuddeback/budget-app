package com.budgetowl.networth.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.asset.persistence.MetalMovementRow;
import com.budgetowl.asset.service.AssetValuer;
import com.budgetowl.asset.service.InvestmentBooks;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.DebtBalanceService;
import com.budgetowl.debt.service.DebtTimeline;
import com.budgetowl.household.persistence.HouseholdRepository;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.networth.service.NetWorthSweep.AccountSeries;
import com.budgetowl.networth.service.NetWorthSweep.AssetSeries;
import com.budgetowl.networth.service.NetWorthSweep.DebtSeries;
import com.budgetowl.transaction.persistence.AccountDayTotal;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Currency;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads one household's data once, in bulk, as the series {@link NetWorthSweep} walks
 * (docs/features/net-worth-history.md).
 *
 * <p><b>Nothing here asks the database per day.</b> Accounts are rolled forward from one grouped
 * query of transactions, debts from one query of payments through {@link DebtBalanceService},
 * assets from every stored value and price. What a day's figure <em>is</em> is not decided here: a
 * debt is read by {@link DebtBalanceService#balanceOn}, an asset by {@link AssetValuer#valueOn},
 * and the household-level rules are {@code NetWorthRules}, the same code today's net worth runs.
 *
 * <p>Read-only, and it takes the household id its caller resolved: the job from the dirty row it is
 * rebuilding, the endpoint from the caller's verified membership. Every query below is scoped to
 * it. Nothing here logs a name or an amount.
 */
@Service
public class NetWorthHistoryEngine {

    /** Before any date a household can have entered. */
    private static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);

    private final HouseholdRepository households;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final AssetRepository assets;
    private final AssetValueRepository assetValues;
    private final MetalEntryRepository metalEntries;
    private final MetalPriceService metalPrices;
    private final DebtBalanceService debtBalances;
    private final InvestmentBooks investments;
    private final Clock clock;

    public NetWorthHistoryEngine(
            HouseholdRepository households,
            AccountRepository accounts,
            TransactionRepository transactions,
            AssetRepository assets,
            AssetValueRepository assetValues,
            MetalEntryRepository metalEntries,
            MetalPriceService metalPrices,
            DebtBalanceService debtBalances,
            InvestmentBooks investments,
            Clock clock) {
        this.households = households;
        this.accounts = accounts;
        this.transactions = transactions;
        this.assets = assets;
        this.assetValues = assetValues;
        this.metalEntries = metalEntries;
        this.metalPrices = metalPrices;
        this.debtBalances = debtBalances;
        this.investments = investments;
        this.clock = clock;
    }

    /**
     * Everything the household's days are computed from.
     *
     * @param householdId resolved by the caller: from a verified membership, or from the dirty row
     *     the job is rebuilding
     */
    @Transactional(readOnly = true)
    public NetWorthSweep.Inputs load(UUID householdId) {
        return loadBoth(householdId).netWorth();
    }

    /**
     * What one rebuild reads: net worth's series and the debt plan's, <b>from one load</b>. The two
     * share each debt's reader, which remembers the day it last answered, so a rebuild that asks
     * both on every day walks every debt's payments once (#73).
     *
     * @param householdId resolved by the caller, as for {@link #load}
     */
    @Transactional(readOnly = true)
    public Loaded loadBoth(UUID householdId) {
        Currency base =
                households
                        .findById(householdId)
                        .orElseThrow(() -> new IllegalStateException("no such household"))
                        .baseCurrency();
        ZoneId zone = clock.getZone();

        List<Account> allAccounts = accounts.findEveryByHouseholdId(householdId);
        Map<UUID, AccountSeries> byAccount = accountSeries(householdId, allAccounts, zone, base);
        List<AccountSeries> accountSeries = new ArrayList<>();
        Map<UUID, Account> accountsById = new HashMap<>();
        for (Account account : allAccounts) {
            accountsById.put(account.id(), account);
            accountSeries.add(byAccount.get(account.id()));
        }

        List<DebtSeries> debtSeries = new ArrayList<>();
        List<DebtPlanSweep.PlanDebt> planDebts = new ArrayList<>();
        debtSeries(householdId, base, zone, accountsById, byAccount, debtSeries, planDebts);
        return new Loaded(
                new NetWorthSweep.Inputs(
                        base, accountSeries, debtSeries, assetSeries(householdId, base, zone)),
                new DebtPlanSweep.Inputs(planDebts));
    }

    /** Both sets of series, built over the same debts. */
    public record Loaded(NetWorthSweep.Inputs netWorth, DebtPlanSweep.Inputs plan) {}

    private Map<UUID, AccountSeries> accountSeries(
            UUID householdId, List<Account> all, ZoneId zone, Currency base) {
        Map<UUID, TreeMap<LocalDate, BigDecimal>> cumulative = new HashMap<>();
        Map<UUID, BigDecimal> running = new HashMap<>();
        for (AccountDayTotal row : transactions.dayTotals(householdId)) {
            BigDecimal total = running.merge(row.accountId(), row.total(), BigDecimal::add);
            cumulative
                    .computeIfAbsent(row.accountId(), id -> new TreeMap<>())
                    .put(row.date(), total);
        }
        Map<UUID, AccountSeries> series = new HashMap<>();
        for (Account account : all) {
            TreeMap<LocalDate, BigDecimal> mine =
                    cumulative.getOrDefault(account.id(), new TreeMap<>());
            LocalDate created = LocalDate.ofInstant(account.createdAt(), zone);
            LocalDate firstKnown =
                    mine.isEmpty() || created.isBefore(mine.firstKey()) ? created : mine.firstKey();
            series.put(
                    account.id(),
                    new AccountSeries(
                            account.id(),
                            account.name(),
                            account.type(),
                            account.currency(),
                            account.openingBalance().amount(),
                            firstKnown,
                            !account.isArchived() && account.currency().equals(base),
                            mine));
        }
        return series;
    }

    private void debtSeries(
            UUID householdId,
            Currency base,
            ZoneId zone,
            Map<UUID, Account> accountsById,
            Map<UUID, AccountSeries> accountSeries,
            List<DebtSeries> series,
            List<DebtPlanSweep.PlanDebt> planDebts) {
        DebtTimeline timeline = debtBalances.timeline(householdId);
        // Each debt's first known day, first, so a debt a card-backed debt took over can stop being
        // counted the day the card's ledger takes over from it (ADR-0092).
        Map<UUID, LocalDate> firstKnownById = new HashMap<>();
        for (Debt debt : timeline.debts()) {
            Account linked = debt.accountId().map(accountsById::get).orElse(null);
            boolean readsFromCard =
                    debt.isBalanceFromAccount()
                            && DebtBalanceService.readsFromItsCard(debt, linked);
            LocalDate known =
                    readsFromCard
                            ? accountSeries.get(linked.id()).firstKnown()
                            : timeline.firstKnownDay(debt);
            if (known != null) {
                firstKnownById.put(debt.id(), known);
            }
        }
        Map<UUID, List<CountedDays.Span>> takenOver = takeovers(timeline, firstKnownById, zone);
        for (Debt debt : timeline.debts()) {
            Account linked = debt.accountId().map(accountsById::get).orElse(null);
            boolean readsFromCard =
                    debt.isBalanceFromAccount()
                            && DebtBalanceService.readsFromItsCard(debt, linked);
            LocalDate firstKnown =
                    readsFromCard
                            ? accountSeries.get(linked.id()).firstKnown()
                            : timeline.firstKnownDay(debt);
            // A card carries what is owed on it; a debt "held at" checking is still owed (#176).
            // One read from its account is carried by it whatever its type says now (L5).
            boolean carriedByAnOpenAccount =
                    linked != null
                            && !linked.isArchived()
                            && (linked.isCard() || debt.isBalanceFromAccount());
            LocalDate settledOn =
                    debt.paidOffAt()
                            .map(instant -> LocalDate.ofInstant(instant, zone))
                            .orElse(null);
            Function<LocalDate, Money> reader =
                    readsFromCard
                            ? null
                            : sameDayOnce(day -> debtBalances.balanceOn(timeline, debt, day));
            // Removed from the plan: counted on the days before it left, and not while a
            // card-backed
            // debt that took it over was counted. One archived before V101 has no date, and keeps
            // the behaviour it had.
            LocalDate archivedOn = archivedOn(debt, zone);
            CountedDays counted = CountedDays.until(archivedOn);
            for (CountedDays.Span span : takenOver.getOrDefault(debt.id(), List.of())) {
                counted = counted.takenOverBetween(span.from(), span.until());
            }
            series.add(
                    new DebtSeries(
                            debt.id(),
                            debt.name(),
                            debt.type(),
                            debt.currency(),
                            debt.accountId().orElse(null),
                            readsFromCard ? linked.id() : null,
                            firstKnown,
                            settledOn,
                            !debt.isPaidOff()
                                    && !debt.isArchived()
                                    && debt.currency().equals(base)
                                    && !carriedByAnOpenAccount,
                            reader,
                            debt.isBalanceFromAccount() && linked != null,
                            counted));
            if (!debt.isArchived() || archivedOn != null) {
                planDebts.add(
                        new DebtPlanSweep.PlanDebt(
                                debt.id(),
                                debt.name(),
                                debt.currency(),
                                readsFromCard ? accountSeries.get(linked.id()) : null,
                                firstKnown,
                                settledOn,
                                !debt.isPaidOff() && !debt.isArchived(),
                                reader,
                                counted));
            }
        }
    }

    /**
     * The days each followed debt's card-backed followers were counted in its place, by the
     * followed debt's id (ADR-0092). Only a follower that was counted takes anything over: one
     * still in the plan from its first known day on, and one removed later only until the day it
     * left, so the debt put back after it counts again from then, as today's net worth and the plan
     * count it. A follower removed with no recorded day cannot be one (V101 added both), and takes
     * nothing over.
     */
    private static Map<UUID, List<CountedDays.Span>> takeovers(
            DebtTimeline timeline, Map<UUID, LocalDate> firstKnownById, ZoneId zone) {
        Map<UUID, List<CountedDays.Span>> takenOver = new HashMap<>();
        for (Debt follower : timeline.debts()) {
            LocalDate from = firstKnownById.get(follower.id());
            if (from == null || follower.replacesDebtId().isEmpty()) {
                continue;
            }
            LocalDate until = archivedOn(follower, zone);
            if (follower.isArchived() && (until == null || !until.isAfter(from))) {
                continue;
            }
            takenOver
                    .computeIfAbsent(follower.replacesDebtId().get(), id -> new ArrayList<>())
                    .add(new CountedDays.Span(from, until));
        }
        return takenOver;
    }

    /** The day an archived debt left the plan, or null: in the plan, or archived before V101. */
    private static LocalDate archivedOn(Debt debt, ZoneId zone) {
        return debt.isArchived()
                ? debt.archivedAt().map(instant -> LocalDate.ofInstant(instant, zone)).orElse(null)
                : null;
    }

    /**
     * Remembers the last day answered. Net worth and the plan's history both read every debt on
     * every day; the debt's own cursor is meant to move forward one day at a time, and asking it
     * twice for the same day should cost a comparison, not a second derivation.
     */
    private static Function<LocalDate, Money> sameDayOnce(Function<LocalDate, Money> read) {
        return new Function<>() {
            private LocalDate day;
            private Money answer;

            @Override
            public Money apply(LocalDate asked) {
                if (!asked.equals(day)) {
                    answer = read.apply(asked);
                    day = asked;
                }
                return answer;
            }
        };
    }

    private List<AssetSeries> assetSeries(UUID householdId, Currency base, ZoneId zone) {
        List<Asset> owned = assets.findAllForHousehold(householdId);
        Map<UUID, List<AssetValue>> manual = new HashMap<>();
        for (AssetValue row : assetValues.findHistoryFrom(householdId, EARLIEST)) {
            manual.computeIfAbsent(row.assetId(), id -> new ArrayList<>()).add(row);
        }
        Map<Metal, List<MetalPrice>> spot = new EnumMap<>(Metal.class);
        if (owned.stream().anyMatch(Asset::isLivePriced)) {
            for (MetalPrice row : metalPrices.historyFrom(EARLIEST)) {
                spot.computeIfAbsent(row.metal(), metal -> new ArrayList<>()).add(row);
            }
        }
        // What each holding held on a day, so a sale does not rewrite the days before it (#103).
        Map<UUID, MetalMovements.Timeline> held = new HashMap<>();
        if (owned.stream().anyMatch(Asset::isLivePriced)) {
            Map<UUID, List<MetalMovements.Movement>> movements = new HashMap<>();
            for (MetalMovementRow entry : metalEntries.findMovementsOfLivePriced(householdId)) {
                movements
                        .computeIfAbsent(entry.assetId(), id -> new ArrayList<>())
                        .add(entry.movement());
            }
            movements.forEach((id, own) -> held.put(id, new MetalMovements.Timeline(own)));
        }
        // What each investment valued from its holdings held and was worth, by the day (#99).
        Map<UUID, InvestmentBook> books =
                investments
                        .load(
                                householdId,
                                owned.stream().filter(Asset::isValuedFromHoldings).toList())
                        .books();
        List<AssetSeries> series = new ArrayList<>();
        for (Asset asset : owned) {
            AssetValuer.Cursor cursor =
                    new AssetValuer.Cursor(
                            asset,
                            manual.getOrDefault(asset.id(), List.of()),
                            asset.isLivePriced()
                                    ? spot.getOrDefault(asset.metal().orElseThrow(), List.of())
                                    : List.of(),
                            held.get(asset.id()),
                            books.get(asset.id()));
            // Held means today's rules count it: in the base currency and worth something today.
            // A metal with no price yet is worth nothing today, and must not stop the history of
            // everything else.
            boolean countedToday =
                    asset.currency().equals(base)
                            && AssetValuer.valueOn(
                                            asset, LocalDate.now(clock), manual, spot, held, books)
                                    != null;
            series.add(
                    new AssetSeries(
                            asset.id(),
                            asset.name(),
                            asset.kind(),
                            firstKnownDay(asset, manual, spot, zone, books.get(asset.id())),
                            countedToday,
                            cursor::valueOn));
        }
        return series;
    }

    /**
     * An asset's first value; a metal holding's first price on or after the day it was added. Null
     * when it has none.
     */
    private static LocalDate firstKnownDay(
            Asset asset,
            Map<UUID, List<AssetValue>> manual,
            Map<Metal, List<MetalPrice>> spot,
            ZoneId zone,
            InvestmentBook book) {
        if (asset.isLivePriced()) {
            LocalDate added = LocalDate.ofInstant(asset.createdAt(), zone);
            for (MetalPrice price : spot.getOrDefault(asset.metal().orElseThrow(), List.of())) {
                if (!price.day().isBefore(added)) {
                    return price.day();
                }
            }
            return null;
        }
        List<AssetValue> values = manual.getOrDefault(asset.id(), List.of());
        LocalDate firstValue = values.isEmpty() ? null : values.getFirst().valueAsOf();
        if (book != null && book.firstEntryDate().isPresent()) {
            // An investment valued from its holdings is known from its first entry, or from the
            // value it had before, whichever is earlier (#99).
            LocalDate firstEntry = book.firstEntryDate().get();
            return firstValue == null || firstEntry.isBefore(firstValue) ? firstEntry : firstValue;
        }
        return firstValue;
    }
}
