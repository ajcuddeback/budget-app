package com.budgetowl.networth.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.asset.service.NetWorthRules;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Net worth on every day of a range, from data that is already in memory: the as-of engine of
 * docs/features/net-worth-history.md, with no database, no clock and no household.
 *
 * <p>Each day is {@link NetWorthRules#count} applied to each part's figure <b>as of that day</b>.
 * The rules are shared with today's net worth, so a past day cannot be counted differently from
 * today; what is here is only <em>which figure</em> each part has on a day, and <em>where history
 * starts</em>.
 *
 * <p><b>Where history starts.</b> Every item has a first known day. History starts on the latest
 * one among the items held today that a point counts, because before it a total would be missing a
 * part and "nothing guessed" (owner decision 2). Items no longer held count from their own first
 * known day and move nothing. An item held today with no value at all makes every day
 * unrebuildable, so there is no start.
 */
public final class NetWorthSweep {

    /**
     * History never starts before this, whatever a household entered: a first known day in year 1
     * would be 739,000 days to build. The same 1900 as every date this API accepts ({@code
     * CalendarRange}); a row that was stored before that rule is read as if it were this day.
     */
    public static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);

    private NetWorthSweep() {}

    /**
     * @param opening the opening balance, in the account's currency
     * @param firstKnown the earlier of the day it was created and its first transaction
     * @param held open today, in the base currency: counted by today's rules, so it sets the start
     * @param cumulative the running total of its transactions at the end of each day that has any
     */
    public record AccountSeries(
            UUID id,
            String name,
            AccountType type,
            Currency currency,
            BigDecimal opening,
            LocalDate firstKnown,
            boolean held,
            NavigableMap<LocalDate, BigDecimal> cumulative) {

        public AccountSeries {
            Objects.requireNonNull(currency, "currency");
            Objects.requireNonNull(opening, "opening");
            Objects.requireNonNull(firstKnown, "firstKnown");
        }

        /** The opening balance and every transaction dated on or before {@code day}. */
        Money balanceOn(LocalDate day) {
            var latest = cumulative.floorEntry(day);
            BigDecimal posted = latest == null ? BigDecimal.ZERO : latest.getValue();
            return Money.of(opening.add(posted), currency);
        }
    }

    /**
     * @param accountId the account it is held at or read from, or null. A debt whose balance an
     *     account that counts already carries is counted through the account
     * @param cardId the account its balance is read from (a card in the plan), or null for a debt
     *     with an anchor of its own
     * @param firstKnown its first anchor, or for a card the card's first known day. Null when
     *     nothing is known
     * @param settledOn the day it was paid off, or null
     * @param held unsettled, unarchived, in the base currency and not carried by an open account
     * @param balanceOn what it owed on a day, from an anchor; unused for a card
     * @param readsFromItsAccount its balance is read from {@code accountId}, which carries it in
     *     net worth whatever that account's type says now (#176 review, L5)
     * @param counted the days it is counted on: before it was removed from the plan, and not while
     *     a card-backed debt that took it over was counted instead (ADR-0092)
     */
    public record DebtSeries(
            UUID id,
            String name,
            DebtType type,
            Currency currency,
            UUID accountId,
            UUID cardId,
            LocalDate firstKnown,
            LocalDate settledOn,
            boolean held,
            Function<LocalDate, Money> balanceOn,
            boolean readsFromItsAccount,
            CountedDays counted) {

        public DebtSeries {
            counted = counted == null ? CountedDays.EVERY_DAY : counted;
        }

        /** A debt counted on every day it is known, as before archive dates (V101). */
        public DebtSeries(
                UUID id,
                String name,
                DebtType type,
                Currency currency,
                UUID accountId,
                UUID cardId,
                LocalDate firstKnown,
                LocalDate settledOn,
                boolean held,
                Function<LocalDate, Money> balanceOn,
                boolean readsFromItsAccount) {
            this(
                    id,
                    name,
                    type,
                    currency,
                    accountId,
                    cardId,
                    firstKnown,
                    settledOn,
                    held,
                    balanceOn,
                    readsFromItsAccount,
                    CountedDays.EVERY_DAY);
        }

        /** A debt whose balance is its own, from its anchors. */
        public DebtSeries(
                UUID id,
                String name,
                DebtType type,
                Currency currency,
                UUID accountId,
                UUID cardId,
                LocalDate firstKnown,
                LocalDate settledOn,
                boolean held,
                Function<LocalDate, Money> balanceOn) {
            this(
                    id,
                    name,
                    type,
                    currency,
                    accountId,
                    cardId,
                    firstKnown,
                    settledOn,
                    held,
                    balanceOn,
                    false);
        }
    }

    /**
     * @param firstKnown its first value (a metal: its first price on or after it was added), or
     *     null when it has none yet
     * @param held in the base currency, which every asset is today
     * @param valueOn what it was worth on a day, or null for none
     */
    public record AssetSeries(
            UUID id,
            String name,
            AssetKind kind,
            LocalDate firstKnown,
            boolean held,
            Function<LocalDate, Money> valueOn) {}

    /** Everything a household's days are computed from. */
    public record Inputs(
            Currency base,
            List<AccountSeries> accounts,
            List<DebtSeries> debts,
            List<AssetSeries> assets) {

        public Inputs {
            accounts = List.copyOf(accounts);
            debts = List.copyOf(debts);
            assets = List.copyOf(assets);
        }
    }

    /**
     * The first day every part can be rebuilt, and the item that sets it.
     *
     * @param day null when no day can be rebuilt, or when nothing is held
     * @param part the part of the item that sets the start; null with no start
     * @param itemId that item's id; null with no start
     * @param name that item's name; null with no start. Never logged
     */
    public record Start(LocalDate day, Part part, UUID itemId, String name) {

        public static Start none() {
            return new Start(null, null, null, null);
        }
    }

    /** One day: the totals and the breakdown by type. */
    public record Day(LocalDate day, NetWorthRules.Counted counted) {

        /** Part rows of the breakdown, in a stable order. */
        public List<PartAmount> parts() {
            List<PartAmount> rows = new ArrayList<>();
            counted.assetsByKind()
                    .forEach(
                            (kind, amount) ->
                                    rows.add(new PartAmount(Part.ASSET, kind.name(), amount)));
            counted.accountsByType()
                    .forEach(
                            (type, amount) ->
                                    rows.add(new PartAmount(Part.ACCOUNT, type.name(), amount)));
            counted.debtsByType()
                    .forEach(
                            (type, amount) ->
                                    rows.add(new PartAmount(Part.DEBT, type.name(), amount)));
            return rows;
        }
    }

    /** One row of a day's breakdown. */
    public record PartAmount(Part part, String type, Money amount) {}

    /**
     * Where history starts: the latest first known day among the held items. Ties go to the first
     * in the order accounts, debts, assets, so the answer does not change between runs.
     */
    public static Start start(Inputs inputs) {
        LocalDate latest = null;
        Part part = null;
        UUID itemId = null;
        String name = null;
        for (AccountSeries account : inputs.accounts()) {
            if (account.held() && (latest == null || account.firstKnown().isAfter(latest))) {
                latest = account.firstKnown();
                part = Part.ACCOUNT;
                itemId = account.id();
                name = account.name();
            }
        }
        for (DebtSeries debt : inputs.debts()) {
            if (!debt.held()) {
                continue;
            }
            if (debt.firstKnown() == null) {
                return Start.none();
            }
            if (latest == null || debt.firstKnown().isAfter(latest)) {
                latest = debt.firstKnown();
                part = Part.DEBT;
                itemId = debt.id();
                name = debt.name();
            }
        }
        for (AssetSeries asset : inputs.assets()) {
            if (!asset.held()) {
                continue;
            }
            if (asset.firstKnown() == null) {
                return Start.none();
            }
            if (latest == null || asset.firstKnown().isAfter(latest)) {
                latest = asset.firstKnown();
                part = Part.ASSET;
                itemId = asset.id();
                name = asset.name();
            }
        }
        if (latest == null) {
            return Start.none();
        }
        return new Start(latest.isBefore(EARLIEST) ? EARLIEST : latest, part, itemId, name);
    }

    /**
     * Each day from {@code from} to {@code to}, both included, that is on or after {@link #start}.
     * Nothing before the start, and nothing at all when there is none.
     */
    public static List<Day> sweep(Inputs inputs, LocalDate from, LocalDate to) {
        Start start = start(inputs);
        if (start.day() == null) {
            return List.of();
        }
        Map<UUID, AccountSeries> accountsById = new HashMap<>();
        for (AccountSeries account : inputs.accounts()) {
            accountsById.put(account.id(), account);
        }
        List<Day> days = new ArrayList<>();
        LocalDate first = from.isBefore(start.day()) ? start.day() : from;
        for (LocalDate day = first; !day.isAfter(to); day = day.plusDays(1)) {
            days.add(new Day(day, countOn(inputs, accountsById, day)));
        }
        return List.copyOf(days);
    }

    /**
     * A reader of single days that builds its look-ups once. For a caller that walks the days
     * itself, oldest first, because it reads something else beside net worth on each of them and
     * must not walk the same series twice (the debt plan's history, #73).
     */
    public static Function<LocalDate, Day> reader(Inputs inputs) {
        Map<UUID, AccountSeries> accountsById = new HashMap<>();
        for (AccountSeries account : inputs.accounts()) {
            accountsById.put(account.id(), account);
        }
        return day -> new Day(day, countOn(inputs, accountsById, day));
    }

    /** One day, whether or not it is before the start: for tests and for reading a single day. */
    public static Day on(Inputs inputs, LocalDate day) {
        Map<UUID, AccountSeries> accountsById = new HashMap<>();
        for (AccountSeries account : inputs.accounts()) {
            accountsById.put(account.id(), account);
        }
        return new Day(day, countOn(inputs, accountsById, day));
    }

    private static NetWorthRules.Counted countOn(
            Inputs inputs, Map<UUID, AccountSeries> accountsById, LocalDate day) {
        List<NetWorthRules.AssetItem> assets = new ArrayList<>();
        for (AssetSeries asset : inputs.assets()) {
            boolean known = asset.firstKnown() != null && !asset.firstKnown().isAfter(day);
            assets.add(
                    new NetWorthRules.AssetItem(
                            asset.id(),
                            asset.name(),
                            asset.kind(),
                            known ? asset.valueOn().apply(day) : null));
        }

        List<NetWorthRules.AccountItem> accounts = new ArrayList<>();
        for (AccountSeries account : inputs.accounts()) {
            if (!account.firstKnown().isAfter(day)) {
                accounts.add(
                        new NetWorthRules.AccountItem(
                                account.id(),
                                account.name(),
                                account.type(),
                                account.balanceOn(day)));
            }
        }

        List<NetWorthRules.DebtItem> debts = new ArrayList<>();
        for (DebtSeries debt : inputs.debts()) {
            if (debt.firstKnown() == null || debt.firstKnown().isAfter(day)) {
                continue;
            }
            if (!debt.counted().countsOn(day)) {
                continue;
            }
            boolean paidOff = debt.settledOn() != null && !day.isBefore(debt.settledOn());
            Money balance;
            if (paidOff) {
                balance = Money.zero(debt.currency());
            } else if (debt.cardId() != null) {
                balance = accountsById.get(debt.cardId()).balanceOn(day).negated();
            } else {
                balance = debt.balanceOn().apply(day);
            }
            debts.add(
                    new NetWorthRules.DebtItem(
                            debt.id(),
                            debt.name(),
                            debt.type(),
                            debt.accountId(),
                            paidOff,
                            balance,
                            debt.readsFromItsAccount()));
        }
        return NetWorthRules.count(inputs.base(), assets, accounts, debts);
    }
}
