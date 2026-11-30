package com.budgetowl.asset.service;

import com.budgetowl.account.service.AccountPage;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.AssetValuer.Valued;
import com.budgetowl.asset.service.AssetViews.KindTotal;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.AssetViews.NotInTotal;
import com.budgetowl.asset.service.AssetViews.Part;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private final Clock clock;

    public NetWorthService(
            MembershipService memberships,
            AssetRepository assets,
            AssetValueRepository values,
            AssetValuer valuer,
            AccountService accounts,
            DebtBalanceService debtBalances,
            MetalPriceService metalPrices,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.values = values;
        this.valuer = valuer;
        this.accounts = accounts;
        this.debtBalances = debtBalances;
        this.metalPrices = metalPrices;
        this.clock = clock;
    }

    /** A {@code VIEWER} may read it, as everything. */
    @Transactional(readOnly = true)
    public NetWorthView netWorth(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        Currency base = household.baseCurrency();
        List<NotInTotal> notInTotal = new ArrayList<>();

        List<Asset> owned = assets.findAllForHousehold(household.id());
        Map<UUID, Valued> valued = valuer.valueAll(household.id(), owned);
        Money assetTotal = Money.zero(base);
        Map<AssetKind, Money> byKind = new EnumMap<>(AssetKind.class);
        Map<AssetKind, Integer> countByKind = new EnumMap<>(AssetKind.class);
        for (Asset asset : owned) {
            Money value = valued.get(asset.id()).value();
            if (value == null) {
                continue;
            }
            if (!value.currency().equals(base)) {
                notInTotal.add(new NotInTotal(Part.ASSET, asset.id(), asset.name(), value));
                continue;
            }
            assetTotal = assetTotal.plus(value);
            byKind.merge(asset.kind(), value, Money::plus);
            countByKind.merge(asset.kind(), 1, Integer::sum);
        }

        Money accountTotal = Money.zero(base);
        Set<UUID> openAccounts = new HashSet<>();
        for (AccountView account : openAccounts(actorId)) {
            openAccounts.add(account.id());
            if (!account.balance().currency().equals(base)) {
                notInTotal.add(
                        new NotInTotal(
                                Part.ACCOUNT, account.id(), account.name(), account.balance()));
                continue;
            }
            accountTotal = accountTotal.plus(account.balance());
        }

        Money debtTotal = Money.zero(base);
        for (DebtFacts facts : debtBalances.factsFor(household.id(), false)) {
            Debt debt = facts.debt();
            if (debt.isPaidOff() || debt.accountId().map(openAccounts::contains).orElse(false)) {
                continue;
            }
            if (!facts.balance().currency().equals(base)) {
                notInTotal.add(new NotInTotal(Part.DEBT, debt.id(), debt.name(), facts.balance()));
                continue;
            }
            debtTotal = debtTotal.plus(facts.balance());
        }

        List<KindTotal> kinds = new ArrayList<>();
        for (Map.Entry<AssetKind, Money> kind : byKind.entrySet()) {
            kinds.add(
                    new KindTotal(kind.getKey(), kind.getValue(), countByKind.get(kind.getKey())));
        }
        return new NetWorthView(
                base.getCurrencyCode(),
                assetTotal.plus(accountTotal).minus(debtTotal),
                assetTotal,
                accountTotal,
                debtTotal,
                kinds,
                notInTotal,
                trend(household.id(), base, owned),
                owned.size());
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

        List<TrendPoint> points = new ArrayList<>();
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            LocalDate asOf = month.equals(last) ? today : month.atEndOfMonth();
            Money total = Money.zero(base);
            boolean any = false;
            for (Asset asset : counted) {
                Money value = valueOn(asset, asOf, manual, spot);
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

    private static Money valueOn(
            Asset asset,
            LocalDate day,
            Map<UUID, List<AssetValue>> manual,
            Map<Metal, List<MetalPrice>> spot) {
        if (asset.isLivePriced()) {
            MetalPrice latest = null;
            for (MetalPrice row : spot.getOrDefault(asset.metal().orElseThrow(), List.of())) {
                if (!row.day().isAfter(day)) {
                    latest = row;
                }
            }
            return latest == null ? null : asset.valueAt(latest.price());
        }
        AssetValue latest = null;
        for (AssetValue row : manual.getOrDefault(asset.id(), List.of())) {
            if (!row.valueAsOf().isAfter(day)) {
                latest = row;
            }
        }
        return latest == null ? null : Money.of(latest.value(), asset.currency());
    }
}
