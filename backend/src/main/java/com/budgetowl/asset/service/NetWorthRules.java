package com.budgetowl.asset.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.service.AssetViews.NotInTotal;
import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Currency;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The household-level rules of net worth, <b>in one place</b>: what is counted, what is left out
 * and what is counted once (docs/features/assets.md, docs/features/net-worth-history.md).
 *
 * <p>{@link NetWorthService} applies them to today's figures and the net worth history applies them
 * to each past day's. Both call this class, so the two cannot drift: the history's defining
 * property is that a past point equals what today's rules give for that day, and a second copy of
 * the rules would be the first thing to break it (docs/memory/gotchas.md, <em>A figure composed
 * from two services can fall between their definitions</em>).
 *
 * <ul>
 *   <li>An asset with no value is left out; a value in another currency is listed, not added.
 *   <li>An account's balance counts, a card's negative one against. The accounts passed in are the
 *       ones that count: the caller decides which are open.
 *   <li>A debt counts at its balance unless it is settled, or its balance is already in a card that
 *       counts (the card's own debt, or one held at it) — counting both would count it twice. Only
 *       a card carries a debt (#176): one "held at" checking or savings, as an older form allowed,
 *       is still owed and still counts.
 * </ul>
 *
 * <p>Pure: no clock, no database, no household. The caller has already resolved the figures.
 */
public final class NetWorthRules {

    private NetWorthRules() {}

    /**
     * @param value null when there is none, which is not zero
     */
    public record AssetItem(UUID id, String name, AssetKind kind, Money value) {}

    public record AccountItem(UUID id, String name, AccountType type, Money balance) {}

    /**
     * @param accountId the account the debt is held at or read from, or null
     * @param paidOff the debt is settled, and counts for nothing
     * @param balanceFromAccount the debt's balance is read from its account (a card in the plan):
     *     that account carries it whatever its type says now (#176 review, L5)
     */
    public record DebtItem(
            UUID id,
            String name,
            DebtType type,
            UUID accountId,
            boolean paidOff,
            Money balance,
            boolean balanceFromAccount) {

        /** A debt with a balance of its own, held at {@code accountId} or nothing. */
        public DebtItem(
                UUID id,
                String name,
                DebtType type,
                UUID accountId,
                boolean paidOff,
                Money balance) {
            this(id, name, type, accountId, paidOff, balance, false);
        }
    }

    /** The household's net worth under the rules, in its base currency. */
    public record Counted(
            Currency base,
            Money netWorth,
            Money assets,
            Money accounts,
            Money debts,
            Map<AssetKind, Money> assetsByKind,
            Map<AssetKind, Integer> assetCountByKind,
            Map<AccountType, Money> accountsByType,
            Map<DebtType, Money> debtsByType,
            List<NotInTotal> notInTotal) {

        public Counted {
            // Unmodifiable views, not copies: Map.copyOf would lose the enums' declaration order.
            assetsByKind = Collections.unmodifiableMap(assetsByKind);
            assetCountByKind = Collections.unmodifiableMap(assetCountByKind);
            accountsByType = Collections.unmodifiableMap(accountsByType);
            debtsByType = Collections.unmodifiableMap(debtsByType);
            notInTotal = List.copyOf(notInTotal);
        }
    }

    /**
     * Applies the rules.
     *
     * <p>Iteration order is the caller's, and {@code assetsByKind} is an {@link EnumMap}, so the
     * kinds come back in declaration order — as they always did.
     */
    public static Counted count(
            Currency base,
            Collection<AssetItem> assets,
            Collection<AccountItem> accounts,
            Collection<DebtItem> debts) {
        List<NotInTotal> notInTotal = new ArrayList<>();

        Money assetTotal = Money.zero(base);
        Map<AssetKind, Money> byKind = new EnumMap<>(AssetKind.class);
        Map<AssetKind, Integer> countByKind = new EnumMap<>(AssetKind.class);
        for (AssetItem asset : assets) {
            Money value = asset.value();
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
        Map<AccountType, Money> byAccountType = new EnumMap<>(AccountType.class);
        // Only a card carries a debt held at it (#176): its balance is what the debt owes, so the
        // debt is counted through it. A debt "held at" checking or savings is still owed. A debt
        // that reads its balance from its account is carried by that account whatever its type
        // says now, so changing a card's type never counts it twice (#176 review, L5).
        Set<UUID> countedCards = new HashSet<>();
        Set<UUID> countedAccounts = new HashSet<>();
        for (AccountItem account : accounts) {
            countedAccounts.add(account.id());
            if (account.type() == AccountType.CREDIT_CARD) {
                countedCards.add(account.id());
            }
            if (!account.balance().currency().equals(base)) {
                notInTotal.add(
                        new NotInTotal(
                                Part.ACCOUNT, account.id(), account.name(), account.balance()));
                continue;
            }
            accountTotal = accountTotal.plus(account.balance());
            byAccountType.merge(account.type(), account.balance(), Money::plus);
        }

        Money debtTotal = Money.zero(base);
        Map<DebtType, Money> byDebtType = new EnumMap<>(DebtType.class);
        for (DebtItem debt : debts) {
            boolean carried =
                    debt.accountId() != null
                            && (countedCards.contains(debt.accountId())
                                    || (debt.balanceFromAccount()
                                            && countedAccounts.contains(debt.accountId())));
            if (debt.paidOff() || carried) {
                continue;
            }
            if (!debt.balance().currency().equals(base)) {
                notInTotal.add(new NotInTotal(Part.DEBT, debt.id(), debt.name(), debt.balance()));
                continue;
            }
            debtTotal = debtTotal.plus(debt.balance());
            byDebtType.merge(debt.type(), debt.balance(), Money::plus);
        }

        return new Counted(
                base,
                assetTotal.plus(accountTotal).minus(debtTotal),
                assetTotal,
                accountTotal,
                debtTotal,
                byKind,
                countByKind,
                byAccountType,
                byDebtType,
                notInTotal);
    }
}
