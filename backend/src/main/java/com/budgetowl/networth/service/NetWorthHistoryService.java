package com.budgetowl.networth.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.asset.service.NetWorthRules;
import com.budgetowl.asset.service.NetWorthService;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.persistence.NetWorthPointRepository;
import com.budgetowl.networth.persistence.NetWorthPointRepository.StoredPoint;
import com.budgetowl.networth.service.NetWorthHistoryView.PartTotal;
import com.budgetowl.networth.service.NetWorthHistoryView.Point;
import com.budgetowl.networth.service.NetWorthHistoryView.StartsWith;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Net worth over time (docs/features/net-worth-history.md): the cached days, and today computed
 * live by {@link NetWorthService}, so the line always ends where Home says it does.
 *
 * <p>Read-only, and the household is resolved from the caller's verified membership and never from
 * the request. A {@code VIEWER} may read it, as everything.
 */
@Service
public class NetWorthHistoryService {

    private final MembershipService memberships;
    private final NetWorthService netWorth;
    private final NetWorthPointRepository points;
    private final AccountRepository accounts;
    private final DebtRepository debts;
    private final AssetRepository assets;
    private final Clock clock;

    public NetWorthHistoryService(
            MembershipService memberships,
            NetWorthService netWorth,
            NetWorthPointRepository points,
            AccountRepository accounts,
            DebtRepository debts,
            AssetRepository assets,
            Clock clock) {
        this.memberships = memberships;
        this.netWorth = netWorth;
        this.points = points;
        this.accounts = accounts;
        this.debts = debts;
        this.assets = assets;
        this.clock = clock;
    }

    /**
     * @param range {@code 3m}, {@code 1y} or {@code all}
     * @throws com.budgetowl.common.InvalidRequestException {@code validation-failed} for any other
     */
    @Transactional(readOnly = true)
    public NetWorthHistoryView history(UUID actorId, String range) {
        HistoryRange wanted = HistoryRange.parse(range);
        UUID householdId = memberships.requireMembership(actorId).household().id();
        LocalDate today = LocalDate.now(clock);
        LocalDate yesterday = today.minusDays(1);

        // As the last rebuild found it: reading the history does not load the household's data.
        NetWorthPointRepository.StoredStart start =
                points.findStart(householdId)
                        .orElse(new NetWorthPointRepository.StoredStart(null, null, null));

        List<Point> found = new ArrayList<>();
        if (start.startsOn() != null && !start.startsOn().isAfter(yesterday)) {
            LocalDate from =
                    switch (wanted) {
                        case THREE_MONTHS -> today.minusMonths(3);
                        case ONE_YEAR -> today.minusYears(1);
                        case ALL -> start.startsOn();
                    };
            // Never before the start, whatever is still cached: a total missing a part is a guess.
            LocalDate first = from.isBefore(start.startsOn()) ? start.startsOn() : from;
            List<StoredPoint> cached =
                    wanted == HistoryRange.ALL
                            ? points.findMonthEnds(householdId, first, yesterday)
                            : points.findBetween(householdId, first, yesterday);
            for (StoredPoint point : cached) {
                found.add(
                        new Point(
                                point.day(),
                                point.netWorth(),
                                point.assets(),
                                point.accounts(),
                                point.debts()));
            }
        }

        NetWorthRules.Counted live = netWorth.current(actorId);
        found.add(
                new Point(
                        today,
                        live.netWorth().amount(),
                        live.assets().amount(),
                        live.accounts().amount(),
                        live.debts().amount()));

        List<PartTotal> parts = new ArrayList<>();
        live.assetsByKind()
                .forEach(
                        (kind, amount) ->
                                parts.add(new PartTotal(Part.ASSET, kind.name(), amount.amount())));
        live.accountsByType()
                .forEach(
                        (type, amount) ->
                                parts.add(
                                        new PartTotal(Part.ACCOUNT, type.name(), amount.amount())));
        live.debtsByType()
                .forEach(
                        (type, amount) ->
                                parts.add(new PartTotal(Part.DEBT, type.name(), amount.amount())));

        return new NetWorthHistoryView(
                live.base().getCurrencyCode(),
                start.startsOn(),
                startsWith(householdId, start),
                found,
                parts);
    }

    /**
     * The item that sets the start, named as it is now: looked up in the household, never by an id
     * alone. Null when it is gone (deleted since the last rebuild), until the next rebuild finds
     * the new start.
     */
    private StartsWith startsWith(UUID householdId, NetWorthPointRepository.StoredStart start) {
        if (start.part() == null || start.itemId() == null) {
            return null;
        }
        Part part = Part.valueOf(start.part());
        Optional<String> name =
                switch (part) {
                    case ACCOUNT ->
                            accounts.findByIdAndHouseholdId(start.itemId(), householdId)
                                    .map(Account::name);
                    case DEBT ->
                            debts.findByIdAndHouseholdId(start.itemId(), householdId)
                                    .map(Debt::name);
                    case ASSET ->
                            assets.findByIdAndHouseholdId(start.itemId(), householdId)
                                    .map(Asset::name);
                };
        return name.map(found -> new StartsWith(part, found)).orElse(null);
    }
}
