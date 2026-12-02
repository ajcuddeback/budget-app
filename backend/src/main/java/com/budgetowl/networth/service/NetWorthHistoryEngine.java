package com.budgetowl.networth.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.AssetValuer;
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
    private final MetalPriceService metalPrices;
    private final DebtBalanceService debtBalances;
    private final Clock clock;

    public NetWorthHistoryEngine(
            HouseholdRepository households,
            AccountRepository accounts,
            TransactionRepository transactions,
            AssetRepository assets,
            AssetValueRepository assetValues,
            MetalPriceService metalPrices,
            DebtBalanceService debtBalances,
            Clock clock) {
        this.households = households;
        this.accounts = accounts;
        this.transactions = transactions;
        this.assets = assets;
        this.assetValues = assetValues;
        this.metalPrices = metalPrices;
        this.debtBalances = debtBalances;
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

        return new NetWorthSweep.Inputs(
                base,
                accountSeries,
                debtSeries(householdId, base, zone, accountsById, byAccount),
                assetSeries(householdId, base, zone));
    }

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

    private List<DebtSeries> debtSeries(
            UUID householdId,
            Currency base,
            ZoneId zone,
            Map<UUID, Account> accountsById,
            Map<UUID, AccountSeries> accountSeries) {
        DebtTimeline timeline = debtBalances.timeline(householdId);
        List<DebtSeries> series = new ArrayList<>();
        for (Debt debt : timeline.debts()) {
            Account linked = debt.accountId().map(accountsById::get).orElse(null);
            boolean readsFromCard =
                    debt.isBalanceFromAccount()
                            && DebtBalanceService.readsFromItsCard(debt, linked);
            LocalDate firstKnown =
                    readsFromCard
                            ? accountSeries.get(linked.id()).firstKnown()
                            : timeline.firstKnownDay(debt);
            boolean carriedByAnOpenAccount = linked != null && !linked.isArchived();
            series.add(
                    new DebtSeries(
                            debt.id(),
                            debt.name(),
                            debt.type(),
                            debt.currency(),
                            debt.accountId().orElse(null),
                            readsFromCard ? linked.id() : null,
                            firstKnown,
                            debt.paidOffAt()
                                    .map(instant -> LocalDate.ofInstant(instant, zone))
                                    .orElse(null),
                            !debt.isPaidOff()
                                    && !debt.isArchived()
                                    && debt.currency().equals(base)
                                    && !carriedByAnOpenAccount,
                            readsFromCard
                                    ? null
                                    : day -> debtBalances.balanceOn(timeline, debt, day)));
        }
        return series;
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
        List<AssetSeries> series = new ArrayList<>();
        for (Asset asset : owned) {
            AssetValuer.Cursor cursor =
                    new AssetValuer.Cursor(
                            asset,
                            manual.getOrDefault(asset.id(), List.of()),
                            asset.isLivePriced()
                                    ? spot.getOrDefault(asset.metal().orElseThrow(), List.of())
                                    : List.of());
            // Held means today's rules count it: in the base currency and worth something today.
            // A metal with no price yet is worth nothing today, and must not stop the history of
            // everything else.
            boolean countedToday =
                    asset.currency().equals(base)
                            && AssetValuer.valueOn(asset, LocalDate.now(clock), manual, spot)
                                    != null;
            series.add(
                    new AssetSeries(
                            asset.id(),
                            asset.name(),
                            asset.kind(),
                            firstKnownDay(asset, manual, spot, zone),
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
            ZoneId zone) {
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
        return values.isEmpty() ? null : values.getFirst().valueAsOf();
    }
}
