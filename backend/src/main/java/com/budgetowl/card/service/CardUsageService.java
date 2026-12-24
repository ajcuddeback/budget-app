package com.budgetowl.card.service;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.service.AccountPage;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.card.domain.CardUsageSettings;
import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.card.domain.UsageThresholds;
import com.budgetowl.card.persistence.CardUsageSettingsRepository;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Credit limits and how much of each is used (docs/features/money-flow.md, "Credit limits and
 * usage"; #64, #31 parts 1–2).
 *
 * <p>Scoped as everywhere: the household comes from the caller's membership. Any member reads; an
 * {@code OWNER} or {@code MEMBER} may move the thresholds, a {@code VIEWER} may not. Nothing here
 * logs an amount or a name.
 *
 * <p>{@link #thresholds(UUID)} is the one place the household's thresholds are read, for the card's
 * page, a debt's page and anything later (tips, #31 part 3) that wants to say how full a card is.
 */
@Service
public class CardUsageService {

    private static final Logger log = LoggerFactory.getLogger(CardUsageService.class);

    /** The accounts list's largest page. */
    private static final int PAGE_SIZE = 200;

    private final MembershipService memberships;
    private final AccountService accounts;
    private final CardUsageSettingsRepository settings;

    public CardUsageService(
            MembershipService memberships,
            AccountService accounts,
            CardUsageSettingsRepository settings) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.settings = settings;
    }

    /**
     * The household's thresholds, or the defaults when it never changed them. The household id must
     * already be the caller's verified membership's.
     */
    @Transactional(readOnly = true)
    public UsageThresholds thresholds(UUID householdId) {
        return settings.findByHouseholdId(householdId)
                .map(CardUsageSettings::thresholds)
                .orElse(UsageThresholds.DEFAULTS);
    }

    /** Usage of one limit, against the household's thresholds; null without a limit. */
    @Transactional(readOnly = true)
    public CreditUsage usage(UUID householdId, Money owed, Money creditLimit) {
        return creditLimit == null
                ? null
                : CreditUsage.of(owed, creditLimit, thresholds(householdId));
    }

    /** Every card with a limit and the per-currency totals. Any member may read it. */
    @Transactional(readOnly = true)
    public CardUsageView household(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        Currency base = membership.household().baseCurrency();
        UsageThresholds thresholds = thresholds(householdId);

        List<CardUsageView.Card> cards = new ArrayList<>();
        Map<Currency, Sum> sums = new LinkedHashMap<>();
        for (AccountView account : everyAccount(actorId)) {
            if (account.type() != AccountType.CREDIT_CARD
                    || account.cardTerms().creditLimit() == null) {
                continue;
            }
            Currency currency = account.balance().currency();
            Money owed = account.balance().negated();
            Money limit = Money.of(account.cardTerms().creditLimit(), currency);
            cards.add(
                    new CardUsageView.Card(
                            account.id(),
                            account.archived(),
                            CreditUsage.of(owed, limit, thresholds)));
            if (!account.archived()) {
                // A card in credit lends nothing to the others: it counts as owing zero.
                sums.computeIfAbsent(currency, Sum::new)
                        .add(owed.isPositive() ? owed : Money.zero(currency), limit);
            }
        }

        List<CardUsageView.Total> totals = new ArrayList<>();
        for (Sum sum : sums.values()) {
            totals.add(
                    new CardUsageView.Total(
                            CreditUsage.of(sum.owed, sum.limit, thresholds), sum.count));
        }
        totals.sort(
                Comparator.comparing(
                                (CardUsageView.Total total) ->
                                        !total.usage().creditLimit().currency().equals(base))
                        .thenComparing(
                                total -> total.usage().creditLimit().currency().getCurrencyCode()));
        return new CardUsageView(thresholds, cards, totals);
    }

    /**
     * Moves the household's thresholds, or switches the notes off.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}, before anything else
     * @throws InvalidRequestException {@code validation-failed}, reason {@code
     *     thresholds-out-of-order}, naming the first threshold that is not above the one before it
     */
    @Transactional
    public UsageThresholds setThresholds(
            UUID actorId,
            boolean warningsOn,
            int notePercent,
            int warningPercent,
            int highPercent) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        if (warningPercent <= notePercent) {
            throw outOfOrder("warningPercent");
        }
        if (highPercent <= warningPercent) {
            throw outOfOrder("highPercent");
        }
        UsageThresholds wanted =
                new UsageThresholds(warningsOn, notePercent, warningPercent, highPercent);
        settings.upsert(
                householdId,
                wanted.warningsOn(),
                wanted.notePercent(),
                wanted.warningPercent(),
                wanted.highPercent());
        log.info("card usage thresholds changed householdId={} byUserId={}", householdId, actorId);
        return thresholds(householdId);
    }

    private static InvalidRequestException outOfOrder(String field) {
        // In this order every time: Map.of's iteration order changes between JVM runs, which made
        // the committed phone fixture of this error flip on each regeneration.
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("field", field);
        params.put("reason", "thresholds-out-of-order");
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, "each threshold is above the one before it", params);
    }

    /** One currency's running total. */
    private static final class Sum {
        private Money owed;
        private Money limit;
        private int count;

        Sum(Currency currency) {
            this.owed = Money.zero(currency);
            this.limit = Money.zero(currency);
        }

        void add(Money cardOwed, Money cardLimit) {
            owed = owed.plus(cardOwed);
            limit = limit.plus(cardLimit);
            count++;
        }
    }

    /** The household's accounts, every page: a household holds a few dozen at most. */
    private List<AccountView> everyAccount(UUID actorId) {
        List<AccountView> all = new ArrayList<>();
        int page = 0;
        AccountPage found;
        do {
            found = accounts.list(actorId, true, page, PAGE_SIZE);
            all.addAll(found.accounts());
            page++;
        } while (page < found.totalPages());
        return all;
    }
}
