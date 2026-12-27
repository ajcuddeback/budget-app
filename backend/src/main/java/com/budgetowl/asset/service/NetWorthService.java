package com.budgetowl.asset.service;

import com.budgetowl.account.service.AccountPage;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.AssetValuer.Valued;
import com.budgetowl.asset.service.AssetViews.KindTotal;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.AssetViews.TrendPoint;
import com.budgetowl.common.Money;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.DebtBalanceService;
import com.budgetowl.debt.service.DebtFacts;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Net worth: what the household owns minus what it owes, <b>each thing counted once</b>, in its
 * base currency only (docs/features/assets.md).
 *
 * <ul>
 *   <li><b>Assets</b> at {@link AssetValuer}'s value, the same one the asset list shows.
 *   <li><b>Accounts</b> at the balance Accounts shows, open ones only. A card's negative balance is
 *       already a liability here.
 *   <li><b>Debts</b> at the balance the debt's page shows, unarchived and unsettled — except a debt
 *       linked to an open account, whose balance that account already carries. Counting both would
 *       count a card twice.
 * </ul>
 *
 * <p>A home and its mortgage are an asset and a debt, each counted once; equity is not a fourth
 * term. Anything in another currency is listed and not added (ADR-0022).
 *
 * <p>The trend is of <b>assets</b>, because they are the only part with stored history: account and
 * debt balances are derived for today.
 */
@Service
public class NetWorthService {

    /** At most this many month ends, this month's being today. */
    static final int TREND_MONTHS = 12;

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final AssetValuer valuer;
    private final AccountService accounts;
    private final DebtBalanceService debtBalances;
    private final MetalPriceService metalPrices;
    private final InvestmentBooks investments;
    private final Clock clock;

    public NetWorthService(
            MembershipService memberships,
            AssetRepository assets,
            AssetValueRepository values,
            AssetValuer valuer,
            AccountService accounts,
            DebtBalanceService debtBalances,
            MetalPriceService metalPrices,
            InvestmentBooks investments,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.values = values;
        this.valuer = valuer;
        this.accounts = accounts;
        this.debtBalances = debtBalances;
        this.metalPrices = metalPrices;
        this.investments = investments;
        this.clock = clock;
    }

    /** A {@code VIEWER} may read it, as everything. */
    @Transactional(readOnly = true)
    public NetWorthView netWorth(UUID actorId) {
        Today today = today(actorId);
        NetWorthRules.Counted counted = today.counted();
        List<KindTotal> kinds = new ArrayList<>();
        for (Map.Entry<AssetKind, Money> kind : counted.assetsByKind().entrySet()) {
            kinds.add(
                    new KindTotal(
                            kind.getKey(),
                            kind.getValue(),
                            counted.assetCountByKind().get(kind.getKey())));
        }
        return new NetWorthView(
                counted.base().getCurrencyCode(),
                counted.netWorth(),
                counted.assets(),
                counted.accounts(),
                counted.debts(),
                kinds,
                counted.notInTotal(),
                trend(today.householdId(), counted.base(), today.owned()),
                today.owned().size());
    }

    /**
     * Today's figures and their breakdown by type, without the trend: the live point the net worth
     * history appends to its cached days, so the line always ends where Home says it does.
     */
    @Transactional(readOnly = true)
    public NetWorthRules.Counted current(UUID actorId) {
        return today(actorId).counted();
    }

    private record Today(UUID householdId, List<Asset> owned, NetWorthRules.Counted counted) {}

    private Today today(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        Currency base = household.baseCurrency();

        List<Asset> owned = assets.findAllForHousehold(household.id());
        Map<UUID, Valued> valued = valuer.valueAll(household.id(), owned);
        List<NetWorthRules.AssetItem> assetItems = new ArrayList<>();
        for (Asset asset : owned) {
            if (asset.soldOn().isPresent()) {
                // Sold: out of today's net worth, still in its trend and its history (#103).
                continue;
            }
            assetItems.add(
                    new NetWorthRules.AssetItem(
                            asset.id(),
                            asset.name(),
                            asset.kind(),
                            valued.get(asset.id()).value()));
        }

        List<NetWorthRules.AccountItem> accountItems = new ArrayList<>();
        for (AccountView account : openAccounts(actorId)) {
            accountItems.add(
                    new NetWorthRules.AccountItem(
                            account.id(), account.name(), account.type(), account.balance()));
        }

        List<NetWorthRules.DebtItem> debtItems = new ArrayList<>();
        for (DebtFacts facts : debtBalances.factsFor(household.id(), false)) {
            Debt debt = facts.debt();
            debtItems.add(
                    new NetWorthRules.DebtItem(
                            debt.id(),
                            debt.name(),
                            debt.type(),
                            debt.accountId().orElse(null),
                            debt.isPaidOff(),
                            facts.balance(),
                            debt.isBalanceFromAccount()));
        }
        return new Today(
                household.id(),
                owned,
                NetWorthRules.count(base, assetItems, accountItems, debtItems));
    }

    /** Every open account, a page of the largest size at a time. */
    private List<AccountView> openAccounts(UUID actorId) {
        List<AccountView> all = new ArrayList<>();
        int page = 0;
        AccountPage found;
        do {
            found = accounts.list(actorId, false, page, PageResponse.MAXIMUM_SIZE);
            all.addAll(found.accounts());
            page++;
        } while (page < found.totalPages());
        return all;
    }

    /**
     * What the base-currency assets were worth at each month end, for at most {@link #TREND_MONTHS}
     * months ending today, starting at the first month anything had a value.
     */
    private List<TrendPoint> trend(UUID householdId, Currency base, List<Asset> owned) {
        LocalDate today = LocalDate.now(clock);
        YearMonth last = YearMonth.from(today);
        YearMonth first = last.minusMonths(TREND_MONTHS - 1L);
        List<Asset> counted = owned.stream().filter(a -> a.currency().equals(base)).toList();
        if (counted.isEmpty()) {
            return List.of();
        }

        Map<UUID, List<AssetValue>> manual = new HashMap<>();
        for (AssetValue row : values.findHistoryFrom(householdId, first.atDay(1))) {
            manual.computeIfAbsent(row.assetId(), id -> new ArrayList<>()).add(row);
        }
        Map<Metal, List<MetalPrice>> spot = new EnumMap<>(Metal.class);
        if (counted.stream().anyMatch(Asset::isLivePriced)) {
            for (MetalPrice row : metalPrices.historyFrom(first.atDay(1))) {
                spot.computeIfAbsent(row.metal(), metal -> new ArrayList<>()).add(row);
            }
        }

        Map<UUID, MetalMovements.Timeline> held =
                counted.stream().anyMatch(Asset::isLivePriced)
                        ? valuer.heldOverTime(householdId)
                        : Map.of();

        // Investments valued from their holdings are worth what they held each month end (#99).
        Map<UUID, InvestmentBook> books = investments.load(householdId, counted).books();

        List<TrendPoint> points = new ArrayList<>();
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            LocalDate asOf = month.equals(last) ? today : month.atEndOfMonth();
            Money total = Money.zero(base);
            boolean any = false;
            for (Asset asset : counted) {
                Money value = AssetValuer.valueOn(asset, asOf, manual, spot, held, books);
                if (value != null) {
                    total = total.plus(value);
                    any = true;
                }
            }
            if (any || !points.isEmpty()) {
                points.add(new TrendPoint(month, asOf, total));
            }
        }
        return List.copyOf(points);
    }
}
